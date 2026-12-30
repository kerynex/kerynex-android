use crate::{bytes, field, network, wire::api::v1::*, Engine, Message, STANDARD};
use anyhow::{ensure, Result};
use serde_json::{json, Value};

async fn send(input: &Value, path: &str, payload: impl Message) -> Result<Value> {
    network::rpc(&json!({
        "base":field(input, "base")?,
        "device":field(input, "device")?,
        "auth":input["auth"],
        "path":path,
        "body":STANDARD.encode(payload.encode_to_vec())
    }))
    .await
}

fn credentials(
    owner: i32,
    access: String,
    refresh: String,
    expires: i32,
    new_user: bool,
) -> Result<Value> {
    ensure!(
        owner > 0 && !access.is_empty() && !refresh.is_empty(),
        "invalid_session"
    );
    Ok(json!({"owner":owner,"access":access,"refresh":refresh,"expires":expires,"new":new_user}))
}

// Android holds encrypted credentials. Wire formats, response validation and rotation stay here.
pub async fn authenticate(data: &Value) -> Result<Value> {
    if data["op"] == "refresh" {
        let request = RefreshTokenRequest {
            refresh_token: field(data, "refresh")?.into(),
        };
        let result = send(data, "/api.v1.AuthService/RefreshToken", request).await?;
        if result.get("error").is_some() {
            return Ok(result);
        }
        let reply = RefreshTokenResponse::decode(bytes(&result, "body")?.as_slice())?;
        let user = i32::try_from(data["owner"].as_i64().unwrap_or_default())?;
        return credentials(
            user,
            reply.access_token,
            reply.refresh_token,
            reply.expires_in,
            false,
        );
    }
    let device_info = Some(DeviceInput::decode(bytes(data, "info")?.as_slice())?);
    if data["op"] == "verify" {
        let code = field(data, "digits")?;
        ensure!(code.len() == 6 && code.bytes().all(|n| n.is_ascii_digit()));
        let request = VerifyCodeRequest {
            verify_token: field(data, "challenge")?.into(),
            code: code.into(),
            device_info,
        };
        let result = send(data, "/api.v1.AuthService/VerifyCode", request).await?;
        if result.get("error").is_some() {
            return Ok(result);
        }
        let reply = VerifyCodeResponse::decode(bytes(&result, "body")?.as_slice())?;
        return credentials(
            reply.user_id,
            reply.access_token,
            reply.refresh_token,
            reply.expires_in,
            reply.is_new_user,
        );
    }
    let identity_type = i32::try_from(data["kind"].as_i64().unwrap_or_default())?;
    ensure!(matches!(identity_type, 1 | 2));
    let request = LoginPasswordRequest {
        identity_type,
        identity_value: field(data, "identity")?.into(),
        password: field(data, "secret")?.into(),
        device_info,
    };
    let result = send(data, "/api.v1.AuthService/LoginPassword", request).await?;
    if result.get("error").is_some() {
        return Ok(result);
    }
    let reply = LoginPasswordResponse::decode(bytes(&result, "body")?.as_slice())?;
    credentials(
        reply.user_id,
        reply.access_token,
        reply.refresh_token,
        reply.expires_in,
        false,
    )
}

// Never advance the durable checkpoint before Android has applied all events in this page.
pub async fn difference(data: &Value) -> Result<Value> {
    let sn = i32::try_from(data["sn"].as_i64().unwrap_or_default())?;
    let result = send(
        data,
        "/api.v1.SyncService/GetDifference",
        GetDifferenceRequest { sn },
    )
    .await?;
    if result.get("error").is_some() {
        return Ok(result);
    }
    let reply = GetDifferenceResponse::decode(bytes(&result, "body")?.as_slice())?;
    if reply.update_too_long {
        return Ok(json!({"cold":true}));
    }
    ensure!(
        reply.sn >= sn && (!reply.has_more || reply.sn > sn),
        "non_advancing_sync"
    );
    let updates: Vec<_> = reply
        .updates
        .iter()
        .filter(|event| event.sn > sn)
        .map(|event| STANDARD.encode(event.encode_to_vec()))
        .collect();
    Ok(json!({"cold":false,"sn":reply.sn,"more":reply.has_more,"updates":updates}))
}

#[cfg(test)]
mod tests {
    #[test]
    fn invalid_session_is_never_saved() {
        assert!(super::credentials(0, "access".into(), "refresh".into(), 60, false).is_err());
        assert!(super::credentials(1, "access".into(), String::new(), 60, false).is_err());
        assert!(super::credentials(1, "access".into(), "refresh".into(), 60, false).is_ok());
    }
}
