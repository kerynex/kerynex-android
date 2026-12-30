use crate::{bytes, field, method, Engine, STANDARD};
use anyhow::{ensure, Result};
use futures_util::StreamExt;
use reqwest::{redirect::Policy, Body, Client, Url};
use serde_json::{json, Value};
use std::{
    sync::{LazyLock, Mutex},
    time::Duration,
};
use tokio::{fs::File, io::AsyncWriteExt};
use tokio_util::io::ReaderStream;

static POOL: LazyLock<Mutex<Option<Client>>> = LazyLock::new(Default::default);

pub fn reset() -> Result<Value> {
    *POOL.lock().unwrap() = None;
    Ok(json!({}))
}

fn client() -> Result<Client> {
    let mut active = POOL.lock().unwrap();
    if let Some(client) = &*active {
        return Ok(client.clone());
    }
    let client = Client::builder()
        .connect_timeout(Duration::from_secs(15))
        .redirect(Policy::none())
        .build()?;
    *active = Some(client.clone());
    Ok(client)
}

fn target(raw: &str, local: bool) -> Result<Url> {
    let url = Url::parse(raw)?;
    ensure!(url.username().is_empty() && url.password().is_none() && url.fragment().is_none());
    ensure!(url.scheme() == "https" || (local && url.scheme() == "http"));
    Ok(url)
}

pub async fn rpc(data: &Value) -> Result<Value> {
    let path = field(data, "path")?;
    let body = bytes(data, "body")?;
    method(path, &body, false)?;
    let url = target(
        &format!("{}{}", field(data, "base")?.trim_end_matches('/'), path),
        true,
    )?;
    let seconds = if path.contains(".MediaService/") {
        120
    } else {
        30
    };
    let mut request = client()?
        .post(url)
        .timeout(Duration::from_secs(seconds))
        .header("content-type", "application/proto")
        .header("connect-protocol-version", "1")
        .header("connect-timeout-ms", (seconds * 1000).to_string())
        .header("x-kerynex-device-id", field(data, "device")?);
    if let Some(token) = data["auth"].as_str() {
        request = request.header("authorization", token);
    }
    let mut response = request.body(body).send().await?;
    let status = response.status();
    let disabled = response
        .headers()
        .get_all("kerynex-disabled-features")
        .iter()
        .filter_map(|h| h.to_str().ok())
        .collect::<Vec<_>>()
        .join(",");
    let mut payload = Vec::new();
    while let Some(chunk) = response.chunk().await? {
        ensure!(payload.len() + chunk.len() <= 32 * 1024 * 1024);
        payload.extend_from_slice(&chunk);
    }
    if !status.is_success() {
        let detail: Value = serde_json::from_slice(&payload).unwrap_or_default();
        let fallback = match status.as_u16() {
            401 => "unauthenticated",
            403 => "permission_denied",
            429 => "resource_exhausted",
            400 => "invalid_argument",
            404 => "not_found",
            _ => "unavailable",
        };
        return Ok(json!({"error": detail["code"].as_str().unwrap_or(fallback),
            "reason":detail["message"].as_str().filter(|s| s.len() < 96 && s.bytes().all(|c| c.is_ascii_uppercase() || c == b'_'))}));
    }
    method(path, &payload, true)?;
    Ok(json!({"body":STANDARD.encode(payload), "disabled": disabled}))
}

// Storage URLs carry their own signature. Never forward session headers or follow redirects.
pub async fn transfer(data: &Value) -> Result<Value> {
    let path = field(data, "file")?;
    let url = target(field(data, "url")?, data["public"] == true)?;
    let size = data["size"].as_u64();
    let upload = data["put"] == true;
    let mut request = if upload {
        let source = File::open(path).await?;
        let length = source.metadata().await?.len();
        ensure!(Some(length) == size);
        let mut put = client()?
            .put(url)
            .header("content-length", length.to_string());
        for (name, value) in data["headers"].as_object().into_iter().flatten() {
            ensure!(matches!(
                name.to_ascii_lowercase().as_str(),
                "content-type" | "x-oss-forbid-overwrite" | "if-none-match"
            ));
            put = put.header(name.as_str(), value.as_str().unwrap_or_default());
        }
        put.body(Body::wrap_stream(ReaderStream::new(source)))
    } else {
        client()?.get(url).header("accept-encoding", "identity")
    };
    request = request.timeout(Duration::from_secs(150));
    let response = request.send().await?;
    let status = response.status();
    if !status.is_success() || upload {
        return Ok(
            json!({"status":status.as_u16(), "retry":response.headers().get("retry-after").and_then(|v| v.to_str().ok())}),
        );
    }
    let mut output = File::create(path).await?;
    let mut total = 0u64;
    let mut chunks = response.bytes_stream();
    while let Some(next) = chunks.next().await {
        let chunk = next?;
        total += chunk.len() as u64;
        ensure!(total <= size.unwrap_or(1024 * 1024 * 1024));
        output.write_all(&chunk).await?;
    }
    output.flush().await?;
    ensure!(size.is_none_or(|n| n == total));
    Ok(json!({"status":status.as_u16()}))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn checks_route_and_storage_origin() {
        assert!(method("/api.v1.AuthService/GetClientConfig", &[], false).is_ok());
        assert!(method("/unexpected", &[], false).is_err());
        assert!(target("http://example.org", false).is_err());
        assert!(target("https://token@example.org", true).is_err());
    }
}
