use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use uuid::Uuid;

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Specialty { Build, Rail, Industry, Community, Closed }

#[derive(Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase", deny_unknown_fields)]
pub enum CityCommand {
    Public,
    List,
    Apply { city: String, text: String },
    Recruit { city: String, specialty: Specialty },
}

pub(crate) fn canonical_city(id: &str) -> Option<Uuid> {
    Uuid::parse_str(id).ok().filter(|parsed| parsed.to_string() == id)
}

#[tauri::command]
pub fn open_city_card(app: tauri::AppHandle, city: String) -> Result<(), &'static str> {
    use tauri_plugin_opener::OpenerExt;
    let id = canonical_city(&city).ok_or("CITY_UNAVAILABLE")?;
    app.opener().open_url(format!("https://recreated.ru/?city={id}#cities"), None::<&str>)
        .map_err(|_| "UNAVAILABLE")
}

fn request(device: Uuid, command: CityCommand) -> Result<(String, Option<Value>), &'static str> {
    let path = format!("/api/auth/devices/{device}/cities");
    match command {
        CityCommand::List => Ok((path, None)),
        CityCommand::Apply { city, text } => {
            let id = canonical_city(&city).ok_or("CITY_UNAVAILABLE")?;
            if text.trim().is_empty() || text.encode_utf16().count() > 160
                || text.chars().any(|c| c.is_control() || c == '§') {
                return Err("INVALID_MAYOR_ACTION");
            }
            Ok((format!("{path}/{id}/apply"), Some(json!({"text": text.trim()}))))
        }
        CityCommand::Recruit { city, specialty } => {
            let id = canonical_city(&city).ok_or("CITY_UNAVAILABLE")?;
            Ok((format!("{path}/{id}/recruit"), Some(json!({"specialty":specialty}))))
        }
        CityCommand::Public => Err("INVALID_DEVICE"),
    }
}

#[tauri::command]
pub async fn city_board(
    runtime: tauri::State<'_, crate::game::GameRuntime>, command: CityCommand,
) -> Result<Value, &'static str> {
    let base = crate::account::base_url(option_env!("VITE_ACCOUNT_API_BASE_URL").unwrap_or(""))?;
    if matches!(command, CityCommand::Public) {
        let response = crate::device::wire(&base, "/api/website/cities", "GET", None, None).await?;
        if response.status != 200 { return Err("UNAVAILABLE"); }
        return Ok(response.body);
    }

    let user = runtime.account.lock().unwrap().clone().ok_or("INVALID_DEVICE")?;
    let key = crate::credential_store::target(base.as_str());
    let entry = crate::credential_store::read(&key)?.ok_or("INVALID_DEVICE")?;
    if entry.endpoint != base.as_str() || entry.revoke_pending { return Err("INVALID_DEVICE"); }
    let device = Uuid::parse_str(&entry.device_id).map_err(|_| "INVALID_DEVICE")?;
    let (path, body) = request(device, command)?;
    let method = if body.is_some() { "POST" } else { "GET" };
    let response = crate::device::wire(&base, &path, method, Some(&entry.secret), body).await?;
    let current = crate::credential_store::read(&key)?;
    if runtime.account.lock().unwrap().as_ref() != Some(&user)
        || !current.is_some_and(|c| !c.revoke_pending && c.device_id == entry.device_id && c.endpoint == entry.endpoint) {
        return Err("INVALID_DEVICE");
    }
    match response.status {
        200 | 202 => Ok(response.body),
        400 => Err("INVALID_MAYOR_ACTION"),
        401 => Err("INVALID_DEVICE"),
        403 if response.body["code"] == "ACCOUNT_UNAVAILABLE" => Err("ACCOUNT_UNAVAILABLE"),
        403 => Err("MAYOR_ACCESS_DENIED"),
        404 => Err("CITY_UNAVAILABLE"),
        409 if response.body["code"] == "ALREADY_MEMBER" => Err("ALREADY_MEMBER"),
        409 => Err("MAYOR_STALE"),
        429 => Err("RATE_LIMITED"),
        _ => Err("UNAVAILABLE"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    const CITY: &str = "26df6581-d546-4f90-bd7f-80deb1c28a76";

    #[test]
    fn city_commands_use_fixed_paths_and_closed_sets() {
        let device = Uuid::new_v4();
        let base = format!("/api/auth/devices/{device}/cities");
        assert_eq!(request(device, CityCommand::List).unwrap(), (base.clone(), None));
        assert!(request(device, CityCommand::Public).is_err());
        for specialty in ["build", "rail", "industry", "community", "closed"] {
            let command = serde_json::from_value(json!({"kind":"recruit","city":CITY,"specialty":specialty})).unwrap();
            assert_eq!(request(device, command).unwrap(), (format!("{base}/{CITY}/recruit"), Some(json!({"specialty":specialty}))));
        }
        assert!(serde_json::from_value::<CityCommand>(json!({"kind":"recruit","city":CITY,"specialty":"unknown"})).is_err());
        assert!(serde_json::from_value::<CityCommand>(json!({"kind":"apply","city":CITY,"text":"Hi","actor":CITY})).is_err());
        for invalid in [CITY.to_uppercase(), CITY.replace('-', ""), format!("{CITY}/extra"), "bad".into()] {
            assert!(canonical_city(&invalid).is_none());
            assert!(request(device, CityCommand::Apply { city: invalid, text:"Hello".into() }).is_err());
        }
        for invalid in [" ".into(), "§a".into(), "one\ntwo".into(), "🚂".repeat(81)] {
            assert!(request(device, CityCommand::Apply { city:CITY.into(), text:invalid }).is_err());
        }
        let action = CityCommand::Apply { city:CITY.into(), text:" Привет! ".into() };
        assert_eq!(request(device, action).unwrap(), (format!("{base}/{CITY}/apply"), Some(json!({"text":"Привет!"}))));
    }
}
