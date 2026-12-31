use crate::{bytes, field, wire::api::v1::*, Engine, Message, STANDARD};
use anyhow::{ensure, Result};
use futures_util::{SinkExt, StreamExt};
use serde_json::{json, Value};
use std::{
    sync::{Arc, LazyLock, Mutex},
    time::Duration,
};
use tokio::{
    sync::{mpsc, Mutex as AsyncMutex},
    task::JoinHandle,
    time::{sleep, sleep_until, timeout, Instant},
};
use tokio_tungstenite::{connect_async, tungstenite::Message as Frame};

type Inbox = Arc<AsyncMutex<mpsc::Receiver<Value>>>;

struct Session {
    key: i64,
    inbox: Inbox,
    job: JoinHandle<()>,
}

impl Drop for Session {
    fn drop(&mut self) {
        self.job.abort();
    }
}

static SESSION: LazyLock<Mutex<Option<Session>>> = LazyLock::new(Default::default);

pub fn disconnect(data: &Value) -> Result<Value> {
    let mut active = SESSION.lock().unwrap();
    if active
        .as_ref()
        .is_some_and(|s| Some(s.key) == data["key"].as_i64())
    {
        *active = None;
    }
    Ok(json!({}))
}

pub async fn next(data: &Value) -> Result<Value> {
    let key = data["key"].as_i64().unwrap_or_default();
    let inbox = {
        let mut active = SESSION.lock().unwrap();
        if data["start"] == true {
            if active.as_ref().is_some_and(|s| s.key > key) {
                return Ok(json!({"event":"closed"}));
            }
            let (out, rx) = mpsc::channel(128);
            let url = field(data, "url")?.to_owned();
            let auth = AuthRequest {
                token: field(data, "token")?.to_owned(),
                device_info: Some(DeviceInput::decode(bytes(data, "device")?.as_slice())?),
            };
            let job = tokio::spawn(async move {
                let mut delay = 1;
                while !out.is_closed() {
                    if let Ok(()) = connected(&url, &auth, &out, &mut delay).await {
                        break;
                    }
                    if out.send(json!({"event":"retry"})).await.is_err() {
                        break;
                    }
                    sleep(Duration::from_secs(delay)).await;
                    delay = (delay * 2).min(30);
                }
            });
            *active = Some(Session {
                key,
                inbox: Arc::new(AsyncMutex::new(rx)),
                job,
            });
        }
        let session = active
            .as_ref()
            .filter(|s| s.key == key)
            .ok_or_else(|| anyhow::anyhow!("stale"))?;
        session.inbox.clone()
    };
    let mut receiver = inbox.lock().await;
    Ok(receiver
        .recv()
        .await
        .unwrap_or_else(|| json!({"event":"closed"})))
}

async fn connected(
    url: &str,
    auth: &AuthRequest,
    out: &mpsc::Sender<Value>,
    delay: &mut u64,
) -> Result<()> {
    let (mut socket, _) = timeout(Duration::from_secs(15), connect_async(url)).await??;
    let login = ClientFrame {
        request_id: 1,
        r#type: 1,
        payload: Some(client_frame::Payload::AuthRequest(auth.clone())),
    };
    socket
        .send(Frame::Binary(login.encode_to_vec().into()))
        .await?;
    let mut ready = false;
    let mut pong = false;
    let mut id = 1;
    let mut deadline = Instant::now() + Duration::from_secs(30);
    loop {
        tokio::select! {
            _ = sleep_until(deadline) => {
                ensure!(ready && !pong);
                id += 1;
                let ping = ClientFrame {
                    request_id: id, r#type: 2,
                    payload: Some(client_frame::Payload::HeartbeatPing(HeartbeatPing {})),
                };
                socket.send(Frame::Binary(ping.encode_to_vec().into())).await?;
                pong = true;
                deadline = Instant::now() + Duration::from_secs(10);
            }
            incoming = socket.next() => {
                let Some(frame) = incoming else { anyhow::bail!("eof") };
                let bytes = match frame? {
                    Frame::Binary(body) => body,
                    Frame::Close(_) => anyhow::bail!("closed"),
                    _ => continue,
                };
                use server_frame::Payload;
                match ServerFrame::decode(bytes.as_ref())?.payload {
                    Some(Payload::AuthResponse(login)) => {
                        if !login.success {
                            let mut event = json!({"event":"authFailed"});
                            if let Some(detail) = login.error {
                                crate::network::attach_detail(&mut event, detail);
                            }
                            out.send(event).await?;
                            return Ok(());
                        }
                        *delay = 1;
                        ready = true;
                        deadline = Instant::now() + Duration::from_secs(30);
                        out.send(json!({"event":"ready"})).await?;
                    }
                    Some(Payload::HeartbeatPong(_)) if ready => {
                        deadline = Instant::now() + Duration::from_secs(30);
                        pong = false;
                    }
                    Some(Payload::Update(_)) if ready => {
                        // Preserve the original wire fields, including those unknown to prost.
                        out.send(json!({"event":"update", "payload":STANDARD.encode(bytes)})).await?;
                    }
                    Some(Payload::Error(error)) => {
                        let mut event = json!({"event":"failure", "fatal":error.fatal});
                        if let Some(detail) = error.error {
                            crate::network::attach_detail(&mut event, detail);
                        }
                        out.send(event).await?;
                        if error.fatal {
                            return Ok(());
                        }
                    }
                    _ => {}
                }
            }
        }
    }
}
