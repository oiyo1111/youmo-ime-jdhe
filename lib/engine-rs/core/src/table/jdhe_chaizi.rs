// Auto-generated from rime-JDhe opencc/jdh_cf.ocd2
pub static JDHE_CHAIZI: &[(u32, &str)] = &[
];

pub fn lookup_chaizi(text: &[u16]) -> String {
    let s = String::from_utf16_lossy(text);
    let mut parts = Vec::new();
    for ch in s.chars() {
        let cp = ch as u32;
        if let Ok(idx) = JDHE_CHAIZI.binary_search_by_key(&cp, |&(k, _)| k) {
            parts.push(JDHE_CHAIZI[idx].1);
        }
    }
    if parts.is_empty() {
        String::new()
    } else {
        format!("〔{}〕", parts.join("·"))
    }
}
