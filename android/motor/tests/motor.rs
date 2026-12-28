//! El motor con archivos de verdad: hechos con `zip`, `7z`, `tar`… si están instalados, y a mano los que atacan.
use filem_motor::{arbol::*, comprimir::comprime, extraer::*, Marcha};
use std::{fs, io::Write, path::{Path, PathBuf}, process::Command, sync::atomic::Ordering::Relaxed};

struct Tmp(PathBuf);
impl Tmp { fn new(n: &str) -> Self { let p = std::env::temp_dir().join(format!("filem-{n}-{}", std::process::id())); let _ = fs::remove_dir_all(&p); fs::create_dir_all(&p).unwrap(); Tmp(p) } fn p(&self, x: &str) -> PathBuf { self.0.join(x) } }
impl Drop for Tmp { fn drop(&mut self) { let _ = fs::remove_dir_all(&self.0); } }

const T: Topes = Topes { cosas: 10_000, bytes: 4_000_000_000, veces: 200, libres: u64::MAX };
fn pon(p: &Path, b: &[u8]) { fs::create_dir_all(p.parent().unwrap()).unwrap(); fs::write(p, b).unwrap() }
fn ruido(n: usize, mut s: u64) -> Vec<u8> { (0..n).map(|_| { s ^= s << 13; s ^= s >> 7; s ^= s << 17; s as u8 }).collect() }
fn corre(en: &Path, que: &str, con: &[&str]) -> bool {
    match Command::new(que).args(con).current_dir(en).output() { Ok(o) => { assert!(o.status.success(), "{que}: {}", String::from_utf8_lossy(&o.stderr)); true } Err(_) => { eprintln!("sin {que}: no se prueba"); false } }
}
fn saca(t: &Tmp, de: &str, topes: &Topes) -> Result<PathBuf, &'static str> { let a = t.p(&format!("salida-{de}")); fs::create_dir(&a).unwrap(); extrae(&t.p(de), &a, topes, &Marcha::default()).map(|_| a).map_err(|e| e.codigo) }
fn iguales(a: &Path, b: &Path) {
    let lee = |r: &Path| { let mut v = Vec::new(); todo(r, "", &mut v, &Marcha::default()).unwrap(); v.sort(); v.into_iter().map(|(n, p, c)| (n, c, if c { vec![] } else { fs::read(p).unwrap() })).collect::<Vec<_>>() };
    let (x, y) = (lee(a), lee(b));
    assert_eq!(x.iter().map(|e| &e.0).collect::<Vec<_>>(), y.iter().map(|e| &e.0).collect::<Vec<_>>());
    assert!(x == y);
}
fn viaje(t: &Tmp) {
    pon(&t.p("Viaje/a.txt"), &b"hola ".repeat(3000)); pon(&t.p("Viaje/Canción ñ 日本.txt"), b"x"); pon(&t.p("Viaje/vacio"), b"");
    pon(&t.p("Viaje/fotos/b.jpg"), &ruido(3_000_000, 7)); pon(&t.p("Viaje/fotos/c.bin"), &ruido(700_000, 9).iter().map(|b| b % 7).cycle().take(5_000_000).collect::<Vec<_>>());
    fs::create_dir_all(t.p("Viaje/nada")).unwrap();
}

#[test] fn ida_y_vuelta_y_los_zip_los_leen_otros() {
    let t = Tmp::new("ida"); viaje(&t);
    comprime(&[(t.p("Viaje"), "Viaje".into())], &t.p("v.zip"), 3, &Marcha::default()).unwrap();
    iguales(&t.p("Viaje"), &saca(&t, "v.zip", &T).unwrap().join("Viaje"));
    assert!(comprime(&[(t.p("Viaje"), "Viaje".into())], &t.p("v.zip"), 3, &Marcha::default()).is_err(), "nunca encima");
    corre(&t.0, "unzip", &["-tq", "v.zip"]); corre(&t.0, "7z", &["t", "v.zip"]); corre(&t.0, "python3", &["-Ic", "import zipfile;z=zipfile.ZipFile('v.zip');assert z.testzip() is None"]);
    let antes = fs::metadata(t.p("Viaje/a.txt")).unwrap().modified().unwrap(); let despues = fs::metadata(t.p("salida-v.zip/Viaje/a.txt")).unwrap().modified().unwrap();
    assert!(antes.duration_since(despues).unwrap().as_secs() < 1);
}

#[test] fn los_de_otros_programas() {
    let t = Tmp::new("otros"); viaje(&t);
    let mut hay = vec![];
    if corre(&t.0, "python3", &["-Ic", "import shutil,lzma,bz2,gzip\nshutil.make_archive('p','zip','.','Viaje')\nfor f,e in (('tar','p.tar'),('gztar','p.tar.gz'),('bztar','p.tar.bz2'),('xztar','p.tar.xz')): shutil.make_archive('p',f,'.','Viaje')\nd=open('Viaje/a.txt','rb').read()\nopen('a.txt.gz','wb').write(gzip.compress(d[:9])+gzip.compress(d[9:]));open('a.txt.xz','wb').write(lzma.compress(d));open('a.txt.bz2','wb').write(bz2.compress(d))"]) {
        hay.extend(["p.zip", "p.tar", "p.tar.gz", "p.tar.bz2", "p.tar.xz"]);
        for f in ["a.txt.gz", "a.txt.xz", "a.txt.bz2"] { assert!(fs::read(saca(&t, f, &T).unwrap().join("a.txt")).unwrap() == fs::read(t.p("Viaje/a.txt")).unwrap(), "{f}"); assert_eq!(mira(&t.p(f), &T, &Marcha::default()).unwrap()[0].nombre, "a.txt") }
    }
    if corre(&t.0, "7z", &["a", "s.7z", "Viaje"]) { corre(&t.0, "7z", &["a", "-m0=PPMd", "q.7z", "Viaje"]); corre(&t.0, "7z", &["a", "-ms=off", "-m0=BZip2", "r.7z", "Viaje"]); hay.extend(["s.7z", "q.7z", "r.7z"]);
        corre(&t.0, "7z", &["a", "-psecreta", "c1.7z", "Viaje"]); corre(&t.0, "7z", &["a", "-psecreta", "-mhe=on", "c2.7z", "Viaje"]); corre(&t.0, "7z", &["a", "-psecreta", "c3.zip", "Viaje"]);
        for c in ["c1.7z", "c2.7z", "c3.zip"] { assert_eq!(saca(&t, c, &T), Err("ENCRYPTED"), "{c}") } }
    if corre(&t.0, "zstd", &["-q", "p.tar", "-o", "p.tar.zst"]) {
        hay.push("p.tar.zst");
        corre(&t.0, "sh", &["-c", "head -c 1000000 p.tar | zstd -q > m.tar.zst; printf 'P\\052\\115\\030\\003\\000\\000\\000abc' >> m.tar.zst; tail -c +1000001 p.tar | zstd -q >> m.tar.zst"]); hay.push("m.tar.zst");
    }
    for f in hay { let m = mira(&t.p(f), &T, &Marcha::default()).unwrap(); assert!(m.iter().any(|e| e.nombre.ends_with("Canción ñ 日本.txt") && e.bytes == 1), "{f}"); iguales(&t.p("Viaje"), &saca(&t, f, &T).unwrap().join("Viaje")) }
}

fn tar_con(f: &Path, nombre: &str, tipo: u8, datos: &[u8]) {
    let mut h = [0u8; 512]; h[..nombre.len()].copy_from_slice(nombre.as_bytes()); h[100..107].copy_from_slice(b"0000644");
    h[124..135].copy_from_slice(format!("{:011o}", datos.len()).as_bytes()); h[136..147].copy_from_slice(b"00000000000"); h[156] = tipo; h[157..168].copy_from_slice(b"/etc/passwd"); h[257..265].copy_from_slice(b"ustar\x0000");
    h[148..156].fill(b' '); let s: u32 = h.iter().map(|b| *b as u32).sum(); h[148..154].copy_from_slice(format!("{s:06o}").as_bytes()); h[154] = 0;
    let mut o = fs::OpenOptions::new().create(true).append(true).open(f).unwrap(); o.write_all(&h).unwrap(); o.write_all(datos).unwrap(); o.write_all(&vec![0; (512 - datos.len() % 512) % 512]).unwrap();
}

#[test] fn nada_sale_de_la_carpeta() {
    let t = Tmp::new("sale");
    for (i, malo) in ["../malo.txt", "/malo.txt", "ok/../../malo.txt", "..\\malo.txt", "C:\\malo.txt"].iter().enumerate() {
        tar_con(&t.p(&format!("{i}.tar")), malo, b'0', b"mal");
        assert_eq!(saca(&t, &format!("{i}.tar"), &T), Err("UNSAFE_ENTRY"), "{malo}");
        if corre(&t.0, "python3", &["-Ic", &format!("import zipfile;z=zipfile.ZipFile('{i}.zip','w');z.writestr('bien.txt','x');z.writestr({malo:?},'mal')")]) { assert_eq!(saca(&t, &format!("{i}.zip"), &T), Err("UNSAFE_ENTRY")); assert_eq!(fs::read_dir(t.p(&format!("salida-{i}.zip"))).unwrap().count(), 0) }
    }
    // Un enlace a fuera y luego un archivo «dentro» de él: el enlace no se crea.
    tar_con(&t.p("e.tar"), "sal", b'2', b""); tar_con(&t.p("e.tar"), "duro", b'1', b""); tar_con(&t.p("e.tar"), "tubo", b'6', b""); tar_con(&t.p("e.tar"), "sal/x.txt", b'0', b"dentro");
    let a = saca(&t, "e.tar", &T).unwrap();
    assert_eq!(fs::read(a.join("sal/x.txt")).unwrap(), b"dentro"); assert_eq!(fs::read_dir(&a).unwrap().count(), 1);
    // Repetidos, también con otras mayúsculas: numerados.
    for x in ["1", "2", "3"] { tar_con(&t.p("d.tar"), "a.txt", b'0', x.as_bytes()) }
    assert_eq!(fs::read_dir(saca(&t, "d.tar", &T).unwrap()).unwrap().count(), 3);
}

#[test] fn topes() {
    let t = Tmp::new("topes");
    let poco = Topes { bytes: 1_000_000, ..T };
    pon(&t.p("z"), &vec![0; 30 << 20]);
    comprime(&[(t.p("z"), "z".into())], &t.p("z.zip"), 9, &Marcha::default()).unwrap();
    assert_eq!(saca(&t, "z.zip", &T), Err("ZIP_BOMB"));
    if corre(&t.0, "python3", &["-Ic", "import tarfile\nfor m in ('gz','xz','bz2'):\n  a=tarfile.open('z.tar.'+m,'w:'+m);a.add('z');a.close()\na=tarfile.open('l.tar.gz','w:gz',format=tarfile.GNU_FORMAT)\nimport os;a.addfile(tarfile.TarInfo('n'*20000000));a.close()\na=tarfile.open('n.tar','w')\nfor i in range(10001): a.addfile(tarfile.TarInfo(str(i)))\na.close()"]) {
        for m in ["gz", "xz", "bz2"] { assert_eq!(saca(&t, &format!("z.tar.{m}"), &T), Err("ZIP_BOMB"), "{m}"); assert_eq!(mira(&t.p(&format!("z.tar.{m}")), &T, &Marcha::default()).unwrap_err().codigo, "ZIP_BOMB") }
        assert!(matches!(saca(&t, "l.tar.gz", &Topes { veces: 1 << 40, ..T }), Err("TOO_LARGE")));
        assert_eq!(saca(&t, "n.tar", &T), Err("TOO_MANY_ENTRIES"));
    }
    pon(&t.p("r"), &ruido(3_000_000, 3)); tar_con(&t.p("r.tar"), "r", b'0', &ruido(3_000_000, 3));
    comprime(&[(t.p("r"), "r".into())], &t.p("r.zip"), 3, &Marcha::default()).unwrap();
    assert_eq!(saca(&t, "r.zip", &poco), Err("TOO_LARGE")); assert_eq!(saca(&t, "r.tar", &poco), Err("TOO_LARGE"));
    let _ = fs::remove_dir_all(t.p("salida-r.zip")); let _ = fs::remove_dir_all(t.p("salida-r.tar"));
    let lleno = Topes { libres: 10, ..T };
    assert_eq!(saca(&t, "r.zip", &lleno), Err("NO_SPACE")); assert_eq!(saca(&t, "r.tar", &lleno), Err("NO_SPACE"));
}

#[test] fn cancelar_no_deja_nada() {
    let t = Tmp::new("para"); viaje(&t);
    let m = Marcha::default(); m.cancelada.store(true, Relaxed);
    assert_eq!(comprime(&[(t.p("Viaje"), "Viaje".into())], &t.p("v.zip"), 3, &m).unwrap_err().codigo, "CANCELLED"); assert!(!t.p("v.zip").exists());
}

#[test] fn buscar_sumar_y_repetidos() {
    let t = Tmp::new("busca");
    for (n, b) in [("Fotos/Canción.jpg", 100), (".oculta/x.jpg", 5), (".filem/trash/1", 5), ("Android/data/app/x.jpg", 5), ("Docs/a.ts", 7), ("Docs/b.txt", 9)] { pon(&t.p(n), &vec![1; b]) }
    std::os::unix::fs::symlink(t.p("Docs"), t.p("enlace")).unwrap();
    let s = Sitio { raiz: t.0.clone(), ocultos: false, vigilado: true };
    let f = |p: &str| Filtro { palabras: p.into(), extensiones: None, bytes: 0, desde: 0, hasta: i64::MAX, orden: Orden::Grandes, cuantos: 99, tope: 200_000, parecidos: false };
    let v = |p: &str| busca(&s, &["".into()], &f(p), &Marcha::default()).unwrap().into_iter().map(|x| x.ruta).collect::<Vec<_>>();
    assert_eq!(v("cancion"), ["Fotos/Canción.jpg"]); assert_eq!(v(""), ["Fotos/Canción.jpg", "Docs/b.txt", "Docs/a.ts"]);
    assert_eq!(s.lista("").len(), 3); assert!(s.lista("Android").is_empty()); assert_eq!(s.lista("").iter().find(|x| x.ruta == "Android").unwrap().dentro, 0);
    let g = [["jpg".to_string()].into(), ["txt".to_string(), "ts".into()].into()];
    assert_eq!(suma(&s, &["".into()], &g), [(100, 1), (16, 2), (116, 3)]);
    // Mismo tamaño y mismo principio, pero distintos al final: no son copias.
    let mut b = ruido(300_000, 5); pon(&t.p("r/1"), &b); pon(&t.p("r/2"), &b); b[299_999] ^= 1; pon(&t.p("r/3"), &b);
    let m = Marcha::default(); let r = repetidos(&s, 10, 200_000, &m).unwrap();
    assert_eq!(r.len(), 1); assert_eq!(r[0].fichas.iter().map(|f| &f.ruta[..]).collect::<std::collections::HashSet<_>>(), ["r/1", "r/2"].into()); assert_eq!(m.cosas.load(Relaxed), m.de_cosas.load(Relaxed));
}

#[test] fn buscar_perdonando_una_falta() {
    let t = Tmp::new("faltas");
    for n in ["Factura luz enero.pdf", "Año/Canción final.mp3", "IMG_20261224.jpg", "Contrato_casa.docx", "a.b"] { pon(&t.p(n), b"x") }
    let s = Sitio { raiz: t.0.clone(), ocultos: false, vigilado: false };
    let v = |p: &str, parecidos: bool| busca(&s, &["".into()], &Filtro { palabras: p.into(), extensiones: None, bytes: 0, desde: 0, hasta: i64::MAX, orden: Orden::Nuevos, cuantos: 99, tope: 999, parecidos }, &Marcha::default()).unwrap().into_iter().map(|x| x.ruta).collect::<Vec<_>>();
    let factura = ["Factura luz enero.pdf"];
    for p in ["fatcura", "factra", "facttura", "gactura", "facturas", "FACTÜRA", "enro factura", "fact"] { assert_eq!(v(p, true), factura, "{p}") }
    for p in ["fatcura", "factra", "facttura", "gactura", "facturas"] { assert!(v(p, false).is_empty(), "{p}") }
    assert_eq!(v("cansion", true), ["Año/Canción final.mp3"]); assert_eq!(v("contrto csaa", true), ["Contrato_casa.docx"]);
    // Dos faltas, palabras cortas y números, no: casi todo se parecería.
    for p in ["fatcrua", "lus", "20261225", "facturaxy", "xyzw", "q"] { assert!(v(p, true).is_empty(), "{p}") }
}

/// Archivos buenos con golpes al azar: nunca se cuelga, ni sale de la carpeta, ni pide memoria sin medida.
#[test] fn dañados() {
    let t = Tmp::new("golpes"); pon(&t.p("V/a.txt"), &b"hola ".repeat(400)); pon(&t.p("V/b/c.bin"), &ruido(3000, 4));
    let mut hay = vec!["v.zip"]; comprime(&[(t.p("V"), "V".into())], &t.p("v.zip"), 3, &Marcha::default()).unwrap();
    if corre(&t.0, "7z", &["a", "v.7z", "V"]) { hay.push("v.7z"); if corre(&t.0, "7z", &["a", "-mhc=off", "h.7z", "V"]) { hay.push("h.7z") } if corre(&t.0, "7z", &["a", "-m0=PPMd", "w.7z", "V"]) { hay.push("w.7z") } }
    if corre(&t.0, "python3", &["-Ic", "import shutil\nfor f in ('tar','gztar','bztar','xztar'): shutil.make_archive('v',f,'.','V')"]) { hay.extend(["v.tar", "v.tar.gz", "v.tar.bz2", "v.tar.xz"]) }
    if corre(&t.0, "zstd", &["-q", "v.tar"]) { hay.push("v.tar.zst") }
    let mut s = std::env::var("SEMILLA").ok().and_then(|x| x.parse().ok()).unwrap_or(0x9E37_79B9_7F4A_7C15u64);
    let veces = std::env::var("GOLPES").ok().and_then(|x| x.parse().ok()).unwrap_or(150);
    let mut azar = |n: usize| { s ^= s << 13; s ^= s >> 7; s ^= s << 17; s as usize % n };
    for f in hay {
        let bueno = fs::read(t.p(f)).unwrap();
        for i in 0..veces {
            let mut b = bueno.clone();
            for _ in 0..=azar(4) { let k = if azar(2) == 0 { azar(b.len()) } else { let n = b.len(); if f.ends_with("7z") && azar(2) == 0 { 8 + azar(24) } else { n - 1 - azar(n.min(300)) } }; b[k] = [azar(256) as u8, 0xFF, 0x7F, 0][azar(4)] }
            if azar(6) == 0 { b.truncate(azar(b.len()).max(1)) }
            if f.ends_with("7z") { arregla_7z(&mut b) }
            fs::write(t.p(&format!("x{f}")), &b).unwrap();
            let a = t.p("golpe"); fs::create_dir(&a).unwrap();
            let _ = std::panic::catch_unwind(|| { let _ = mira(&t.p(&format!("x{f}")), &T, &Marcha::default()); let _ = extrae(&t.p(&format!("x{f}")), &a, &Topes { bytes: 50_000_000, ..T }, &Marcha::default()); });
            fs::remove_dir_all(&a).unwrap_or_else(|e| panic!("{f} {i}: {e}"));
        }
    }
    let quedan: Vec<_> = fs::read_dir(&t.0).unwrap().map(|e| e.unwrap().file_name().into_string().unwrap()).filter(|n| !n.contains('.') && n != "V").collect();
    assert!(quedan.is_empty(), "{quedan:?}");
}
/// Rehace las sumas de control del 7z, para que los golpes lleguen al lector y no se paren en la puerta.
fn arregla_7z(b: &mut [u8]) {
    if b.len() < 32 { return }
    let (en, n) = (u64::from_le_bytes(b[12..20].try_into().unwrap()), u64::from_le_bytes(b[20..28].try_into().unwrap()));
    if let Some(h) = en.checked_add(32).and_then(|i| i.checked_add(n).map(|f| (i, f))).and_then(|(i, f)| b.get(i as usize..f as usize)) { let c = crc32fast::hash(h); b[28..32].copy_from_slice(&c.to_le_bytes()) }
    let c = crc32fast::hash(&b[12..32]); b[8..12].copy_from_slice(&c.to_le_bytes());
}
