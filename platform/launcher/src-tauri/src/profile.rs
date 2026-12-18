//! Owner-only profile; device credential stays in native credential storage.
use serde_json::{Value,json};
use reqwest::{Url,redirect::Policy};
use std::{fs,io::{Read,Write},time::Duration};
use base64::Engine;
fn skin_url(raw:&str)->Option<Url>{
    let u=Url::parse(raw).ok()?;let h=u.path().strip_prefix("/texture/")?;
    if u.scheme()!="https"||u.host_str()!=Some("textures.minecraft.net")||u.port().is_some()||!u.username().is_empty()||u.password().is_some()||u.query().is_some()||u.fragment().is_some()||!(32..=64).contains(&h.len())||!h.bytes().all(|b|b.is_ascii_hexdigit()&&!b.is_ascii_uppercase()){return None;}Some(u)
}
fn png(bytes:&[u8])->bool{bytes.len()>=24&&bytes.len()<=131072&&bytes[..8]==[137,80,78,71,13,10,26,10]&&bytes[12..16]==*b"IHDR"&&u32::from_be_bytes(bytes[16..20].try_into().unwrap())==64&&matches!(u32::from_be_bytes(bytes[20..24].try_into().unwrap()),32|64)}
async fn texture(url:Url)->Option<String>{
    let root=crate::game::root().ok()?;fs::create_dir_all(&root).ok()?;let hash=url.path().strip_prefix("/texture/")?.to_owned();
    let cache=crate::update::safe(&root,&format!(".recreated/avatars/{hash}.png")).ok()?;
    let existing=fs::File::open(&cache).ok().and_then(|f|{let mut b=Vec::new();f.take(131073).read_to_end(&mut b).ok()?;png(&b).then_some(b)});
    let bytes=if let Some(b)=existing{b}else{
        let response=reqwest::Client::builder().redirect(Policy::none()).timeout(Duration::from_secs(6)).build().ok()?.get(url).send().await.ok()?;
        if !response.status().is_success()||response.content_length().is_some_and(|n|n>131072){return None;}
        let mut stream=response;let mut b=Vec::new();while let Some(chunk)=stream.chunk().await.ok()?{if b.len()+chunk.len()>131072{return None;}b.extend_from_slice(&chunk);}if !png(&b){return None;}
        if let Some(parent)=cache.parent(){if fs::create_dir_all(parent).is_ok(){if let Ok(temp)=crate::update::safe(&root,&format!(".recreated/avatars/{hash}.tmp")){if let Ok(mut f)=fs::OpenOptions::new().create_new(true).write(true).open(&temp){if f.write_all(&b).is_ok(){drop(f);let _=fs::rename(&temp,&cache);}else{drop(f);let _=fs::remove_file(&temp);}}}}}
        b
    };Some(format!("data:image/png;base64,{}",base64::engine::general_purpose::STANDARD.encode(bytes)))
}
#[tauri::command]
pub async fn launcher_profile(runtime:tauri::State<'_,crate::game::GameRuntime>)->Result<Value,String>{
    fetch_profile(runtime, "profile").await
}

#[tauri::command]
pub async fn online_players(runtime: tauri::State<'_, crate::game::GameRuntime>, target: Option<String>) -> Result<Value, String> {
    let path = match target {
        Some(id) => format!("players/{}/profile", uuid::Uuid::parse_str(&id).map_err(|_| "Invalid player")?),
        None => "players/profile".to_owned(),
    };
    fetch_profile(runtime, &path).await
}

async fn fetch_profile(runtime: tauri::State<'_, crate::game::GameRuntime>, path: &str) -> Result<Value, String> {
    let username=runtime.account.lock().unwrap().clone().ok_or("Сначала войдите в аккаунт")?;
    let base=crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or("")).map_err(str::to_string)?;
    let entry=crate::credential_store::read(&crate::credential_store::target(base.as_str())).map_err(str::to_string)?.ok_or("PROFILE_UNAUTHORIZED")?;
    if entry.endpoint!=base.as_str()||entry.revoke_pending||uuid::Uuid::parse_str(&entry.device_id).is_err(){return Err("PROFILE_UNAUTHORIZED".into());}
    let response=crate::device::wire(&base,&format!("/api/auth/devices/{}/{path}",entry.device_id),"GET",Some(&entry.secret),None).await.map_err(str::to_string)?;
    if matches!(response.status, 401 | 403) {return Err("PROFILE_UNAUTHORIZED".into());}
    if response.status!=200{return Err("Не удалось обновить игровой профиль".into());}
    let mut profile = response.body;
    let custom = profile.get_mut("customSkin").and_then(|v| v.get_mut("png")).map(Value::take);
    let skin = if let Some(raw) = custom.as_ref().and_then(Value::as_str) {
        let bytes = base64::engine::general_purpose::STANDARD.decode(raw).map_err(|_| "INVALID_SKIN")?;
        if !png(&bytes) { return Err("INVALID_SKIN".into()); }
        Some(format!("data:image/png;base64,{raw}"))
    } else if let Some(url) = profile["skinUrl"].as_str().and_then(skin_url) {
        texture(url).await
    } else { None };
    let current = crate::credential_store::read(&crate::credential_store::target(base.as_str()))
        .map_err(str::to_string)?;
    if runtime.account.lock().unwrap().as_ref()!=Some(&username)
        || !current.is_some_and(|device| !device.revoke_pending && device.device_id == entry.device_id
            && device.endpoint == entry.endpoint && device.secret == entry.secret) {
        return Err("PROFILE_UNAUTHORIZED".into());
    }
    Ok(json!({"profile":profile,"skinData":skin}))
}
#[cfg(test)]mod tests{use super::*;#[test]fn external_skin_sources_are_rejected(){assert!(skin_url(&format!("https://textures.minecraft.net/texture/{}","a".repeat(64))).is_some());for u in ["https://127.0.0.1/texture/aaaa","http://textures.minecraft.net/texture/aaaa","https://textures.minecraft.net.evil/texture/aaaa","https://user@textures.minecraft.net/texture/aaaa"]{assert!(skin_url(u).is_none());}assert!(!png(b"not a skin"));}}

#[derive(serde::Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase", deny_unknown_fields)]
pub enum Change {
    Nickname { nickname: String },
    Password { current: String, replacement: String },
}

#[tauri::command]
pub async fn change_profile(
    runtime: tauri::State<'_, crate::game::GameRuntime>,
    owner: String,
    change: Change,
) -> Result<Value, &'static str> {
    let user = runtime.account.lock().unwrap().clone().ok_or("INVALID_DEVICE")?;
    let owner = uuid::Uuid::parse_str(&owner).map_err(|_| "INVALID_DEVICE")?.to_string();
    let base = crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or(""))?;
    let target = crate::credential_store::target(base.as_str());
    let entry = crate::credential_store::read(&target)?.ok_or("INVALID_DEVICE")?;
    if entry.endpoint != base.as_str() || entry.revoke_pending || uuid::Uuid::parse_str(&entry.device_id).is_err() {
        return Err("INVALID_DEVICE");
    }
    let (operation, body) = match change {
        Change::Nickname { nickname } => ("nickname", json!({"owner":owner, "nickname":nickname})),
        Change::Password { current, replacement } => ("password", json!({
            "owner":owner, "currentPassword":current, "newPassword":replacement
        })),
    };
    let path = format!("/api/auth/devices/{}/profile/{operation}", entry.device_id);
    let response = crate::device::wire(&base, &path, "POST", Some(&entry.secret), Some(body)).await?;
    if runtime.account.lock().unwrap().as_ref() != Some(&user) { return Err("INVALID_DEVICE"); }
    if operation == "password" && response.status == 204 { return Ok(Value::Null); }
    if operation == "nickname" && response.status == 200 {
        return Ok(json!({"nickname":response.body["nickname"], "nextRenameAt":response.body["nextRenameAt"]}));
    }
    let code = response.body["code"].as_str().unwrap_or("");
    for known in ["INVALID_DEVICE","INVALID_NICKNAME","RENAME_COOLDOWN","NAME_TAKEN","NO_CHARACTER",
                  "INVALID_PASSWORD","PASSWORD_UNCHANGED","INCORRECT_PASSWORD","RATE_LIMITED"] {
        if known == code { return Err(known); }
    }
    if matches!(response.status, 404 | 405) { return Err("UPDATE_REQUIRED"); }
    Err("CHANGE_FAILED")
}

#[tauri::command]
pub async fn social_view(runtime: tauri::State<'_, crate::game::GameRuntime>) -> Result<Value, String> {
    let data = fetch_profile(runtime, "social/profile").await?;
    Ok(data["profile"].clone())
}

#[tauri::command]
pub async fn chat_request(
    runtime: tauri::State<'_, crate::game::GameRuntime>, command: Value,
) -> Result<Value, &'static str> {
    let user = runtime.account.lock().unwrap().clone().ok_or("INVALID_DEVICE")?;
    let base = crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or(""))?;
    let key = crate::credential_store::target(base.as_str());
    let entry = crate::credential_store::read(&key)?.ok_or("INVALID_DEVICE")?;
    if entry.endpoint != base.as_str() || entry.revoke_pending { return Err("INVALID_DEVICE"); }
    let device = uuid::Uuid::parse_str(&entry.device_id).map_err(|_| "INVALID_DEVICE")?;
    let path = format!("/api/auth/devices/{device}/chat");
    let response = crate::device::wire(&base, &path, "POST", Some(&entry.secret), Some(command)).await?;
    if runtime.account.lock().unwrap().as_ref() != Some(&user) { return Err("INVALID_DEVICE"); }
    match response.status {
        200 => Ok(response.body),
        404 => Err("NOT_FOUND"),
        429 => Err("BUSY"),
        _ => Err("CHAT_FAILED"),
    }
}

#[tauri::command]
pub async fn social_action(
    runtime: tauri::State<'_, crate::game::GameRuntime>,
    owner: String, kind: String, target: String, revision: u64,
) -> Result<(), &'static str> {
    let user = runtime.account.lock().unwrap().clone().ok_or("INVALID_DEVICE")?;
    let base = crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or(""))?;
    let key = crate::credential_store::target(base.as_str());
    let entry = crate::credential_store::read(&key)?.ok_or("INVALID_DEVICE")?;
    let device = uuid::Uuid::parse_str(&entry.device_id).map_err(|_| "INVALID_DEVICE")?;
    if entry.endpoint != base.as_str() || entry.revoke_pending { return Err("INVALID_DEVICE"); }
    let body = json!({"owner":owner,"kind":kind,"target":target,"revision":revision});
    let path = format!("/api/auth/devices/{device}/social");
    let response = crate::device::wire(&base, &path, "POST", Some(&entry.secret), Some(body)).await?;
    if runtime.account.lock().unwrap().as_ref() != Some(&user) { return Err("INVALID_DEVICE"); }
    match response.status {
        204 => Ok(()),
        409 => Err("STALE"),
        429 => Err("BUSY"),
        _ => Err("SOCIAL_FAILED"),
    }
}

#[tauri::command]
pub async fn skin_change(
    runtime: tauri::State<'_, crate::game::GameRuntime>, owner: String, character: String,
    pixels: Option<String>, slim: bool, reset: bool,
) -> Result<(), &'static str> {
    let user = runtime.account.lock().unwrap().clone().ok_or("INVALID_DEVICE")?;
    let base = crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or(""))?;
    let key = crate::credential_store::target(base.as_str());
    let entry = crate::credential_store::read(&key)?.ok_or("INVALID_DEVICE")?;
    let device = uuid::Uuid::parse_str(&entry.device_id).map_err(|_| "INVALID_DEVICE")?;
    if entry.endpoint != base.as_str() || entry.revoke_pending { return Err("INVALID_DEVICE"); }
    if reset != pixels.is_none() || pixels.as_ref().is_some_and(|p| p.len() != 21848) {
        return Err("INVALID_SKIN");
    }
    let body = json!({"owner":owner,"character":character,"pixels":pixels,"slim":slim,"reset":reset});
    let path = format!("/api/auth/devices/{device}/skin");
    let response = crate::device::wire(&base, &path, "POST", Some(&entry.secret), Some(body)).await?;
    if runtime.account.lock().unwrap().as_ref() != Some(&user) { return Err("INVALID_DEVICE"); }
    match response.status {
        204 => Ok(()),
        400 => Err("INVALID_SKIN"),
        401 | 403 => Err("INVALID_DEVICE"),
        404 | 405 => Err("UPDATE_REQUIRED"),
        429 => Err("RATE_LIMITED"),
        _ => Err("SAVE_FAILED"),
    }
}
