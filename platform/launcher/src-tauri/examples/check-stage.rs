fn main() {
    for name in ["latest/update.json","versions/0.1.21/candidate.json"] {
        let url=format!("https://api.recreated.ru/launcher/{name}");
        let client=reqwest::blocking::Client::builder().https_only(true).timeout(std::time::Duration::from_secs(12)).redirect(reqwest::redirect::Policy::none()).build().unwrap();
        let response=client.get(url).send().unwrap().error_for_status().unwrap();
        let envelope:serde_json::Value=serde_json::from_slice(&response.bytes().unwrap()).unwrap();
        let bytes=|s:&str| -> Vec<u8> {(0..s.len()).step_by(2).map(|i|u8::from_str_radix(&s[i..i+2],16).unwrap()).collect()};
        let key=ed25519_dalek::VerifyingKey::from_bytes(&bytes(include_str!("../release-public-key.hex").trim()).try_into().unwrap()).unwrap();
        let sig=ed25519_dalek::Signature::from_slice(&bytes(envelope["signature"].as_str().unwrap())).unwrap();
        key.verify_strict(&serde_json::to_vec(&envelope["manifest"]).unwrap(),&sig).unwrap();
        println!("{} TLS, status and signature verified",name);
    }
}
