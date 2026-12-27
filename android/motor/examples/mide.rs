//! `cargo run --release --example mide -- extrae|mira ARCHIVO`: cuánto tarda el motor.
use filem_motor::{extraer::*, Marcha};
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let t = Topes { cosas: 10_000, bytes: 4_000_000_000, veces: 200, libres: u64::MAX };
    let en = std::env::temp_dir().join(format!("filem-mide-{}", std::process::id()));
    std::fs::create_dir(&en).unwrap();
    let ya = std::time::Instant::now();
    let r = if a[1] == "mira" { mira((&a[2]).as_ref(), &t, &Marcha::default()).map(|v| v.len()) } else { extrae((&a[2]).as_ref(), &en, &t, &Marcha::default()).map(|_| 0) };
    println!("{} {}: {:?} en {:?}", a[1], a[2], r.map_err(|e| e.to_string()), ya.elapsed());
    std::fs::remove_dir_all(&en).unwrap();
}
