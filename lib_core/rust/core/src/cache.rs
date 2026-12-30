use crate::{field, Result};
use anyhow::ensure;
use serde_json::{json, Value};
use std::{
    fs,
    path::Path,
    time::{Duration, SystemTime},
};

const BUDGET: u64 = 512 * 1024 * 1024;

// A file becomes visible only after every byte has arrived and the size check succeeds.
pub fn access(data: &Value) -> Result<Value> {
    let root = Path::new(field(data, "root")?);
    let key = field(data, "key")?;
    ensure!(key.len() == 64 && key.bytes().all(|c| c.is_ascii_hexdigit()));
    fs::create_dir_all(root)?;
    let output = root.join(key);
    let expected = data["size"].as_u64().filter(|n| *n > 0);
    let valid = |p: &Path| {
        p.metadata()
            .is_ok_and(|m| m.is_file() && m.len() > 0 && expected.is_none_or(|n| m.len() == n))
    };
    if let Some(temp) = data["publish"].as_str() {
        let temp = Path::new(temp);
        ensure!(temp.parent() == Some(root) && valid(temp));
        fs::rename(temp, &output)?;
        let _ = trim(root, key);
    }
    if !valid(&output) {
        return Ok(json!({}));
    }
    if let Ok(file) = fs::File::open(&output) {
        let _ = file.set_modified(SystemTime::now());
    }
    Ok(json!({"file":output}))
}

fn trim(root: &Path, keep: &str) -> Result<()> {
    let mut entries = vec![];
    let mut total = 0;
    for item in fs::read_dir(root)?.flatten() {
        let Ok(meta) = item.metadata() else { continue };
        let Ok(at) = meta.modified() else { continue };
        if !meta.is_file() {
            continue;
        }
        if item.path().extension().is_some() {
            if at.elapsed().unwrap_or_default() > Duration::from_secs(86400) {
                let _ = fs::remove_file(item.path());
            }
            continue;
        }
        total += meta.len();
        if item.file_name() != keep {
            entries.push((at, meta.len(), item.path()));
        }
    }
    entries.sort_unstable();
    for (_, len, path) in entries {
        if total <= BUDGET {
            break;
        }
        if fs::remove_file(path).is_ok() {
            total -= len;
        }
    }
    Ok(())
}

fn kind(path: &Path) -> Result<&'static str> {
    use std::io::Read;
    let mut bytes = [0; 48];
    let len = fs::File::open(path)?.read(&mut bytes)?;
    let head = &bytes[..len];
    let brand = head.get(8..12).unwrap_or_default();
    Ok(
        if head.starts_with(b"\xff\xd8")
            || head.starts_with(b"\x89PNG")
            || head.starts_with(b"GIF")
            || [b"WEBP", b"heic", b"mif1", b"avif"]
                .iter()
                .any(|tag| brand == *tag)
        {
            "photos"
        } else if head.starts_with(b"ID3")
            || head.starts_with(b"OggS")
            || head.starts_with(b"fLaC")
            || head.starts_with(b"#!AMR")
            || brand == b"WAVE"
            || brand == b"M4A "
            || head.first() == Some(&0xff)
        {
            "audio"
        } else if head.get(4..8) == Some(b"ftyp")
            || head.starts_with(b"\x1a\x45\xdf\xa3")
            || brand == b"AVI "
        {
            "videos"
        } else {
            "files"
        },
    )
}

pub fn manage(data: &Value) -> Result<Value> {
    let root = Path::new(field(data, "root")?);
    let mut sizes = std::collections::BTreeMap::<&str, u64>::new();
    if root.is_dir() {
        for item in fs::read_dir(root)? {
            let entry = item?;
            let name = entry.file_name();
            let Some(name) = name.to_str() else { continue };
            if name.len() != 64
                || !name.bytes().all(|v| v.is_ascii_hexdigit())
                || !entry.file_type()?.is_file()
            {
                continue;
            }
            let path = entry.path();
            let category = kind(&path)?;
            if data["clear"][category] == true {
                fs::remove_file(path)?;
            } else {
                *sizes.entry(category).or_default() += entry.metadata()?.len();
            }
        }
    }
    Ok(json!(sizes))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn publishes_only_complete_files_and_clears_one_category() -> Result<()> {
        let folder = std::env::temp_dir().join(format!(
            "kerynex-test-{}-{}",
            std::process::id(),
            SystemTime::now()
                .duration_since(SystemTime::UNIX_EPOCH)?
                .as_nanos()
        ));
        fs::create_dir(&folder)?;
        let temporary = folder.join("photo.part");
        let file = folder.join("unrelated.txt");
        fs::write(&temporary, b"\xff\xd8")?;
        fs::write(&file, "keep")?;
        let mut item =
            json!({"root": folder, "key": "1".repeat(64), "publish": temporary, "size": 4});
        assert!(access(&item).is_err());
        item["size"] = json!(2);
        access(&item)?;
        item["publish"] = Value::Null;
        assert!(access(&item)?["file"].is_string());
        fs::write(folder.join("2".repeat(64)), "OggS")?;
        let totals = manage(&json!({"root":folder}))?;
        assert_eq!(totals["photos"], 2);
        assert_eq!(totals["audio"], 4);
        let remaining = manage(&json!({"root":folder,"clear":{"photos":true}}))?;
        assert_eq!(remaining, json!({"audio":4}));
        assert!(access(&item)?["file"].is_null());
        assert_eq!(fs::read_to_string(&file)?, "keep");
        fs::remove_file(file)?;
        fs::remove_file(folder.join("2".repeat(64)))?;
        fs::remove_dir(folder)?;
        Ok(())
    }
}
