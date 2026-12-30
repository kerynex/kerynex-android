mod cache;
mod gateway;
mod network;
mod session;
mod storage;

use anyhow::{anyhow, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use prost::Message;
use serde_json::{json, Value};
use std::{
    collections::HashMap,
    sync::{LazyLock, Mutex},
};
use tokio::runtime::{Builder, Runtime};
use tokio_util::sync::CancellationToken;

mod wire {
    include!(concat!(env!("OUT_DIR"), "/wire.rs"));
}
include!(concat!(env!("OUT_DIR"), "/methods.rs"));

static RUNTIME: LazyLock<Runtime> = LazyLock::new(|| {
    Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .build()
        .expect("runtime")
});
static CALLS: LazyLock<Mutex<HashMap<i64, CancellationToken>>> = LazyLock::new(Default::default);

fn field<'a>(input: &'a Value, name: &str) -> Result<&'a str> {
    input[name].as_str().ok_or_else(|| anyhow!("missing_field"))
}

fn bytes(input: &Value, name: &str) -> Result<Vec<u8>> {
    Ok(STANDARD.decode(field(input, name)?)?)
}

pub fn cancel(ticket: i64) {
    if let Some(token) = CALLS.lock().unwrap().get(&ticket) {
        token.cancel();
    }
}

fn dispatch(ticket: i64, input: &[u8]) -> Result<Value> {
    let data: Value = serde_json::from_slice(input)?;
    let op = field(&data, "op")?;
    match op {
        "manage_cache" => return cache::manage(&data),
        "cache" => return cache::access(&data),
        "db" => return storage::run(&data),
        "reset" => return network::reset(),
        "disconnect" => return gateway::disconnect(&data),
        "sequence" => {
            let sn = data["current"].as_i64().unwrap_or_default();
            let incoming = data["incoming"].as_i64().unwrap_or_default();
            return Ok(json!({"decision": sequence(sn, incoming, data["gap"] == true)}));
        }
        _ => {}
    }
    let token = CancellationToken::new();
    CALLS.lock().unwrap().insert(ticket, token.clone());
    let result = RUNTIME.block_on(async {
        tokio::select! {
            biased;
            _ = token.cancelled() => Ok(json!({"error":"cancelled"})),
            result = async {
                match op {
                    "rpc" => network::rpc(&data).await,
                    "verify" | "password" | "refresh" => session::authenticate(&data).await,
                    "difference" => session::difference(&data).await,
                    "transfer" => network::transfer(&data).await,
                    "gateway" => gateway::next(&data).await,
                    _ => Err(anyhow!("unknown_operation"))
                }
            } => result
        }
    });
    CALLS.lock().unwrap().remove(&ticket);
    result
}

// Never let a URL, a storage path or a token reach a toast or crash report.
pub fn execute(ticket: i64, input: &[u8]) -> Vec<u8> {
    let output = match dispatch(ticket, input) {
        Ok(value) => value,
        Err(err) => {
            let code = if err.downcast_ref::<rusqlite::Error>().is_some() {
                "storage"
            } else if err
                .downcast_ref::<reqwest::Error>()
                .is_some_and(|e| e.is_timeout())
            {
                "deadline_exceeded"
            } else {
                "unavailable"
            };
            json!({"error":code})
        }
    };
    output.to_string().into_bytes()
}

fn sequence(current: i64, incoming: i64, allow_gap: bool) -> &'static str {
    if incoming <= current {
        "IGNORE"
    } else if allow_gap && incoming > current + 1 {
        "FETCH_GAP"
    } else {
        "APPLY"
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn detects_duplicate_and_gap() {
        assert_eq!(super::sequence(9, 9, true), "IGNORE");
        assert_eq!(super::sequence(9, 13, true), "FETCH_GAP");
        assert_eq!(super::sequence(9, 13, false), "APPLY");
    }
}
