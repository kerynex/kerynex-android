use super::*;
use anyhow::ensure;
use rusqlite::{
    params_from_iter,
    types::{Value as Sql, ValueRef},
    Connection, MAIN_DB,
};
use std::{path::Path, time::Duration};

static DATABASES: LazyLock<Mutex<HashMap<i64, Connection>>> = LazyLock::new(Default::default);
const SCHEMA: &str = include_str!("schema.sql");

fn open(path: &str) -> Result<Connection> {
    let mut db = Connection::open(path)?;
    db.busy_timeout(Duration::from_secs(5))?;
    let version: i64 = db.query_row("PRAGMA user_version", [], |row| row.get(0))?;
    ensure!(matches!(version, 0..=3), "unsupported_schema");
    let migrated: bool = db.query_row(
        "SELECT EXISTS(SELECT 1 FROM sqlite_master WHERE name='sync_checkpoint')",
        [],
        |row| row.get(0),
    )?;
    ensure!(version < 2 || migrated, "invalid_schema");
    if !migrated {
        if version == 1 {
            let status: String = db.query_row("PRAGMA quick_check", [], |row| row.get(0))?;
            let hash: String = db.query_row(
                "SELECT identity_hash FROM room_master_table WHERE id=42",
                [],
                |row| row.get(0),
            )?;
            ensure!(
                status == "ok" && hash == "1bee2f1e86566e14794fb69bc75fdd94",
                "invalid_legacy_schema"
            );
            // SQLite backup includes committed WAL pages. A failed validation never resets the source.
            let backup = format!("{path}.before-native");
            db.backup(MAIN_DB, Path::new(&backup), None)?;
        } else {
            let tables: i64 = db.query_row("SELECT count(*) FROM sqlite_master WHERE type='table' AND name NOT IN ('android_metadata','sqlite_sequence')", [], |row| row.get(0))?;
            ensure!(tables == 0, "unknown_schema");
        }
        let tx = db.transaction()?;
        tx.execute_batch(SCHEMA)?;
        tx.commit()?;
    }
    if version < 2 {
        let tx = db.transaction()?;
        tx.execute_batch(include_str!("delivery.sql"))?;
        tx.commit()?;
    }
    if version < 3 {
        let tx = db.transaction()?;
        tx.execute_batch(include_str!("thread.sql"))?;
        tx.commit()?;
    }
    db.execute_batch("PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON;")?;
    // Reconnects must not scan the entire message history on every network change.
    db.execute_batch(
        "CREATE INDEX IF NOT EXISTS idx_unfinished_streams ON messages(conversation_id,message_id)
         WHERE content_kind='stream' AND COALESCE(stream_phase,0)<3",
    )?;
    // Resolve the viewer's alias at read time. Private and group peer IDs can overlap.
    db.execute_batch(
        "CREATE TEMP VIEW conversation_profiles AS
         SELECT c.*, COALESCE(NULLIF(TRIM(p.alias),''),c.display_name) AS title
         FROM conversations c LEFT JOIN contacts p ON c.conversation_type=1 AND p.user_id=c.peer_id",
    )?;
    Ok(db)
}

fn bind(value: &Value) -> Result<Sql> {
    Ok(match value {
        Value::Null => Sql::Null,
        Value::Bool(b) => Sql::Integer(i64::from(*b)),
        Value::Number(n) => {
            if let Some(i) = n.as_i64() {
                Sql::Integer(i)
            } else {
                Sql::Real(n.as_f64().unwrap())
            }
        }
        Value::String(s) => Sql::Text(s.to_string()),
        Value::Object(_) => Sql::Blob(bytes(value, "blob")?),
        _ => anyhow::bail!("unexpected_column"),
    })
}

fn query(db: &Connection, sql: &str, args: &[Sql]) -> Result<Value> {
    let mut statement = db.prepare_cached(sql)?;
    ensure!(statement.readonly());
    let names: Vec<_> = statement
        .column_names()
        .into_iter()
        .map(str::to_owned)
        .collect();
    let mut result = Vec::new();
    let mut rows = statement.query(params_from_iter(args))?;
    while let Some(row) = rows.next()? {
        let mut cells = Vec::with_capacity(names.len());
        for index in 0..names.len() {
            cells.push(match row.get_ref(index)? {
                ValueRef::Null => Value::Null,
                ValueRef::Text(text) => json!(std::str::from_utf8(text)?),
                ValueRef::Blob(b) => json!({"blob":STANDARD.encode(b)}),
                ValueRef::Integer(n) => json!(n),
                ValueRef::Real(n) => json!(n),
            });
        }
        result.push(cells);
    }
    Ok(json!({"names":names,"rows":result}))
}

fn projections(name: &str) -> Result<&'static str> {
    Ok(match name {
        "pending" => "SELECT client_message_id FROM local_messages WHERE send_state != 2 ORDER BY created_at",
        "timeline" => "SELECT m.*,r.payload AS reaction_data FROM messages m LEFT JOIN reaction_snapshots r USING(conversation_id,message_id) WHERE m.conversation_id=? AND message_id>=? ORDER BY message_id DESC LIMIT ?",
        "discussion" => "SELECT m.*,r.payload AS reaction_data FROM messages m LEFT JOIN reaction_snapshots r USING(conversation_id,message_id) WHERE m.conversation_id=?1 AND (m.message_id=?2 OR (m.thread_root_id=?2 AND m.message_id>=?3)) ORDER BY message_id DESC LIMIT ?4",
        "threads" => "SELECT c.*,d.text AS draft_text FROM conversation_profiles c LEFT JOIN drafts d USING(conversation_id) WHERE c.deleted=0",
        "previews" => "SELECT l.* FROM local_messages l JOIN conversations c USING(conversation_id) WHERE c.deleted=0 AND (l.server_message_id IS NULL OR l.server_message_id>c.last_message_id) AND l.created_at>=c.last_message_time ORDER BY l.created_at DESC, l.client_message_id DESC",
        _ => anyhow::bail!("unknown_projection"),
    })
}

pub fn run(data: &Value) -> Result<Value> {
    let id = data["id"].as_i64().ok_or_else(|| anyhow!("database_id"))?;
    let action = field(data, "action")?;
    let mut handles = DATABASES.lock().unwrap();
    if action == "open" {
        handles.insert(id, open(field(data, "file")?)?);
        return Ok(json!({}));
    }
    if action == "close" {
        handles.remove(&id);
        return Ok(json!({}));
    }
    let db = handles.get(&id).ok_or_else(|| anyhow!("closed"))?;
    let args: Vec<Sql> = data["args"]
        .as_array()
        .into_iter()
        .flatten()
        .map(bind)
        .collect::<Result<_>>()?;
    let mut changed = 0;
    match action {
        "begin" => db.execute_batch("BEGIN IMMEDIATE")?,
        "commit" => db.execute_batch("COMMIT")?,
        "rollback" => db.execute_batch("ROLLBACK")?,
        "query" => return query(db, field(data, "sql")?, &args),
        "projection" => return query(db, projections(field(data, "sql")?)?, &args),
        "outbox" => {
            let sql = match field(data, "sql")? {
                "sending" => "UPDATE local_messages SET send_state=0 WHERE client_message_id=? AND send_state!=2",
                "sent" => "UPDATE local_messages SET send_state=2, server_message_id=? WHERE client_message_id=? AND send_state!=2",
                "failed" => "UPDATE local_messages SET send_state=1 WHERE client_message_id=? AND send_state!=2",
                "remove" => "DELETE FROM local_messages WHERE client_message_id=?",
                _ => anyhow::bail!("unknown_state"),
            };
            changed = db.execute(sql, params_from_iter(args))?;
        }
        "write" => changed = db.execute(field(data, "sql")?, params_from_iter(args))?,
        _ => anyhow::bail!("unknown_action"),
    }
    Ok(json!({"changed":changed,"row":if changed==0 {-1} else {db.last_insert_rowid()}}))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn v1_projections_and_rollback() -> Result<()> {
        let db = open(":memory:")?;
        for name in ["pending", "threads", "previews"] {
            assert_eq!(query(&db, projections(name)?, &[])?["rows"], json!([]));
        }
        query(
            &db,
            projections("timeline")?,
            &[1.into(), 0.into(), 10.into()],
        )?;
        query(
            &db,
            projections("discussion")?,
            &[1.into(), 2.into(), 0.into(), 50.into()],
        )?;
        db.execute_batch("BEGIN; INSERT INTO sync_checkpoint VALUES('a', 7); ROLLBACK;")?;
        assert_eq!(
            query(&db, "SELECT * FROM sync_checkpoint", &[])?["rows"],
            json!([])
        );
        Ok(())
    }
}
