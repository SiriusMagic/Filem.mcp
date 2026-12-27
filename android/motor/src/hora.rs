//! La hora de los ZIP es la del reloj de pared, sin zona. La pone y la lee con la zona del teléfono.
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub fn ms(t: SystemTime) -> i64 {
    match t.duration_since(UNIX_EPOCH) { Ok(d) => d.as_millis() as i64, Err(e) => -(e.duration().as_millis() as i64) }
}
pub fn de_ms(ms: i64) -> SystemTime {
    let d = Duration::from_millis(ms.unsigned_abs());
    (if ms >= 0 { UNIX_EPOCH.checked_add(d) } else { UNIX_EPOCH.checked_sub(d) }).unwrap_or(UNIX_EPOCH)
}

/// (fecha, hora) como las guarda un ZIP; antes de 1980, 1980.
pub fn a_dos(ms: i64) -> (u16, u16) {
    let s = ms.div_euclid(1000) as libc::time_t;
    // SAFETY: `tm` es un bloque de números y un puntero que `localtime_r` rellena; cero es válido en todos.
    let tm = unsafe { let mut tm: libc::tm = std::mem::zeroed(); if libc::localtime_r(&s, &mut tm).is_null() { return (0x21, 0) } tm };
    if tm.tm_year < 80 || tm.tm_year > 207 { return (0x21, 0) }
    ((((tm.tm_year - 80) << 9) | ((tm.tm_mon + 1) << 5) | tm.tm_mday) as u16, ((tm.tm_hour << 11) | (tm.tm_min << 5) | (tm.tm_sec.min(59) / 2)) as u16)
}

pub fn de_pared(ano: u16, mes: u8, dia: u8, hora: u8, min: u8, seg: u8) -> Option<i64> {
    // SAFETY: igual que arriba; `mktime` solo lee los campos puestos.
    let s = unsafe {
        let mut tm: libc::tm = std::mem::zeroed();
        tm.tm_year = ano as i32 - 1900; tm.tm_mon = mes as i32 - 1; tm.tm_mday = dia as i32;
        tm.tm_hour = hora as i32; tm.tm_min = min as i32; tm.tm_sec = seg as i32; tm.tm_isdst = -1;
        libc::mktime(&mut tm)
    };
    (s > 0).then_some(s as i64 * 1000)
}
