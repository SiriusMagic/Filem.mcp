//! Escribir un ZIP con todos los núcleos: los archivos pequeños se comprimen varios a la vez, y los grandes por bloques.
//! Lo que ya viene comprimido (fotos, vídeos, música…) se guarda tal cual: comprimirlo otra vez tarda y no ahorra.

use std::fs::{File, OpenOptions};
use std::io::{self, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::Ordering::Relaxed;

use flate2::{write::DeflateEncoder, Compression};
use rayon::prelude::*;

use crate::{arbol, fallo, hora, pardeflate::ParDeflate, Fallo, Marcha};

/// Hasta aquí, un archivo se comprime entero en memoria.
const PEQUENO: u64 = 1 << 20;
/// Lo que puede haber en memoria a la vez de archivos pequeños.
const TANDA: u64 = 16 << 20;
/// Desde aquí se reservan los campos de ZIP64, por si crece.
const ENORME: u64 = 0xF000_0000;
const TOPE32: u64 = 0xFFFF_FFFF;

const YA_COMPRIMIDO: &[&str] = &["jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "mp4", "mkv", "webm", "3gp", "mov", "m4v", "mp3", "m4a",
    "aac", "ogg", "opus", "flac", "amr", "wma", "wmv", "zip", "7z", "rar", "gz", "tgz", "bz2", "xz", "zst", "apk", "apks", "xapk", "aab",
    "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "mmpt2", "mmpt5"];

struct Cuenta<W> { w: W, n: u64 }
impl<W: Write> Write for Cuenta<W> {
    fn write(&mut self, b: &[u8]) -> io::Result<usize> { let k = self.w.write(b)?; self.n += k as u64; Ok(k) }
    fn flush(&mut self) -> io::Result<()> { self.w.flush() }
}

struct Entrada<'a> { nombre: &'a str, metodo: u16, crc: u32, comp: u64, bytes: u64, ms: i64, zip64: bool }

impl Entrada<'_> {
    /// Los campos que van igual delante del archivo y en el índice. [fuera]: en el índice, los tamaños enormes van en el extra.
    fn comun(&self, a: &mut Vec<u8>, extra: usize) {
        let (fecha, h) = hora::a_dos(self.ms);
        for x in [if self.zip64 { 45 } else { 20 }, 0x0800, self.metodo, h, fecha] { a.extend(u16::to_le_bytes(x)) }
        a.extend(self.crc.to_le_bytes());
        for n in [self.comp, self.bytes] { a.extend((if self.zip64 { TOPE32 } else { n } as u32).to_le_bytes()) }
        a.extend((self.nombre.len() as u16).to_le_bytes());
        a.extend((extra as u16).to_le_bytes());
    }
    /// La hora exacta en UTC (la de los ZIP no lleva zona) y, si es enorme, los tamaños en 64 bits.
    fn extra(&self, sitio: Option<u64>) -> Vec<u8> {
        let mut x = vec![0x55, 0x54, 5, 0, 1];
        x.extend((self.ms.div_euclid(1000).clamp(i32::MIN as i64, i32::MAX as i64) as i32).to_le_bytes());
        if self.zip64 {
            x.extend([1, 0, if sitio.is_some() { 24 } else { 16 }, 0]);
            x.extend(self.bytes.to_le_bytes()); x.extend(self.comp.to_le_bytes());
            if let Some(s) = sitio { x.extend(s.to_le_bytes()) }
        }
        x
    }
    fn cabecera(&self) -> Vec<u8> {
        let extra = self.extra(None);
        let mut a = b"PK\x03\x04".to_vec();
        self.comun(&mut a, extra.len());
        a.extend(self.nombre.as_bytes()); a.extend(extra);
        a
    }
    fn indice(&self, sitio: u64, a: &mut Vec<u8>) {
        let otra = Entrada { zip64: self.zip64 || sitio >= TOPE32, ..*self };
        let extra = otra.extra(Some(sitio));
        a.extend(b"PK\x01\x02"); a.extend(20u16.to_le_bytes());
        otra.comun(a, extra.len());
        a.extend([0; 6]); // comentario, disco y atributos internos
        a.extend((if self.nombre.ends_with('/') { 0x10u32 } else { 0 }).to_le_bytes());
        a.extend((if otra.zip64 { TOPE32 } else { sitio } as u32).to_le_bytes());
        a.extend(self.nombre.as_bytes()); a.extend(extra);
    }
}

fn aplasta(de: &[u8], nivel: u32) -> io::Result<Vec<u8>> { let mut e = DeflateEncoder::new(Vec::with_capacity(de.len() / 2 + 64), Compression::new(nivel)); e.write_all(de)?; e.finish() }

fn se_guarda(nombre: &str) -> bool { nombre.rsplit_once('.').is_some_and(|(_, e)| YA_COMPRIMIDO.contains(&e.to_ascii_lowercase().as_str())) }

/// [fuentes]: lo que se comprime y el nombre con que entra. [a] no puede existir; si algo falla, no queda.
pub fn comprime(fuentes: &[(PathBuf, String)], a: &Path, nivel: u32, marcha: &Marcha) -> Result<(), Fallo> {
    marcha.sigue()?;
    let mut hay = Vec::new();
    for (de, nombre) in fuentes { arbol::todo(de, nombre, &mut hay, marcha)? }
    hay.retain(|x| x.1 != a);
    let mut cosas = Vec::with_capacity(hay.len());
    for (nombre, ruta, carpeta) in hay {
        let m = std::fs::metadata(&ruta)?;
        if nombre.len() > 65_000 { return fallo("IO_ERROR", "A path is too long for a ZIP.") }
        cosas.push(Cosa { nombre: if carpeta { nombre + "/" } else { nombre }, ruta, carpeta, bytes: if carpeta { 0 } else { m.len() }, ms: m.modified().map(hora::ms).unwrap_or(0) });
    }
    marcha.de_cosas.store(cosas.len() as u64, Relaxed);
    marcha.de_bytes.store(cosas.iter().map(|c| c.bytes).sum(), Relaxed);
    let f = OpenOptions::new().write(true).create_new(true).open(a)?;
    escribe(&cosas, f, nivel, marcha).inspect_err(|_| { let _ = std::fs::remove_file(a); })
}

struct Cosa { nombre: String, ruta: PathBuf, carpeta: bool, bytes: u64, ms: i64 }

fn escribe(cosas: &[Cosa], f: File, nivel: u32, marcha: &Marcha) -> Result<(), Fallo> {
    let mut w = BufWriter::with_capacity(256 << 10, f);
    let (mut sitio, mut indice) = (0u64, Vec::new());
    let mut resto = cosas;
    while let Some(primera) = resto.first() {
        marcha.sigue()?;
        if primera.bytes > PEQUENO {
            sitio += grande(primera, &mut w, sitio, &mut indice, nivel, marcha)?;
            marcha.cosas.fetch_add(1, Relaxed);
            resto = &resto[1..];
            continue;
        }
        let mut pesan = 0;
        let n = resto.iter().take(4096).take_while(|c| { pesan += c.bytes; c.bytes <= PEQUENO && pesan <= TANDA }).count();
        let hechas: Vec<(Vec<u8>, u16, u32, u64)> = resto[..n].par_iter().map(|c| -> Result<_, Fallo> {
            marcha.sigue()?;
            if c.carpeta { return Ok((Vec::new(), 0, 0, 0)) }
            let mut b = Vec::with_capacity(c.bytes as usize + 1);
            // Si creció desde que se midió, entra lo que se midió.
            File::open(&c.ruta)?.take(c.bytes).read_to_end(&mut b)?;
            let (crc, bytes) = (crc32fast::hash(&b), b.len() as u64);
            marcha.bytes.fetch_add(bytes, Relaxed);
            if bytes > 0 && !se_guarda(&c.nombre) { let z = aplasta(&b, nivel)?; if z.len() < b.len() { return Ok((z, 8, crc, bytes)) } }
            Ok((b, 0, crc, bytes))
        }).collect::<Result<_, _>>()?;
        for (c, (datos, metodo, crc, bytes)) in resto[..n].iter().zip(hechas) {
            let e = Entrada { nombre: &c.nombre, metodo, crc, comp: datos.len() as u64, bytes, ms: c.ms, zip64: false };
            let cabeza = e.cabecera();
            w.write_all(&cabeza)?; w.write_all(&datos)?;
            e.indice(sitio, &mut indice);
            sitio += (cabeza.len() + datos.len()) as u64;
            marcha.cosas.fetch_add(1, Relaxed);
        }
        resto = &resto[n..];
    }
    let (n, largo) = (cosas.len() as u64, indice.len() as u64);
    w.write_all(&indice)?;
    let grande = n >= 0xFFFF || largo >= TOPE32 || sitio >= TOPE32;
    let mut fin = Vec::new();
    if grande {
        fin.extend(b"PK\x06\x06"); fin.extend(44u64.to_le_bytes()); fin.extend([45, 0, 45, 0]); fin.extend([0; 8]);
        for x in [n, n, largo, sitio] { fin.extend(x.to_le_bytes()) }
        fin.extend(b"PK\x06\x07"); fin.extend([0; 4]); fin.extend((sitio + largo).to_le_bytes()); fin.extend(1u32.to_le_bytes());
    }
    fin.extend(b"PK\x05\x06"); fin.extend([0; 4]);
    for _ in 0..2 { fin.extend((n.min(0xFFFF) as u16).to_le_bytes()) }
    for x in [largo, sitio] { fin.extend((x.min(TOPE32) as u32).to_le_bytes()) }
    fin.extend([0; 2]);
    w.write_all(&fin)?;
    w.into_inner().map_err(|e| e.into_error())?.sync_all()?;
    Ok(())
}

/// Un archivo grande, por bloques. La cabecera se escribe dos veces: los tamaños no se saben hasta el final.
fn grande(c: &Cosa, w: &mut BufWriter<File>, sitio: u64, indice: &mut Vec<u8>, nivel: u32, marcha: &Marcha) -> Result<u64, Fallo> {
    let guarda = se_guarda(&c.nombre);
    let mut e = Entrada { nombre: &c.nombre, metodo: if guarda { 0 } else { 8 }, crc: 0, comp: 0, bytes: 0, ms: c.ms, zip64: c.bytes >= ENORME };
    let cabeza = e.cabecera();
    w.write_all(&cabeza)?;
    let mut de = File::open(&c.ruta)?.take(c.bytes);
    let mut cuenta = Cuenta { w: &mut *w, n: 0 };
    if guarda {
        let mut crc = crc32fast::Hasher::new();
        pasa(&mut de, marcha, |b| { crc.update(b); cuenta.write_all(b) })?;
        e.crc = crc.finalize(); e.bytes = cuenta.n;
    } else {
        let mut z = ParDeflate::new(&mut cuenta, nivel);
        pasa(&mut de, marcha, |b| z.write_all(b))?;
        let (_, t) = z.finish()?;
        e.crc = t.crc; e.bytes = t.size;
    }
    e.comp = cuenta.n;
    if !e.zip64 && e.comp.max(e.bytes) >= TOPE32 { return fallo("IO_ERROR", "The file changed while it was read.") }
    w.seek(SeekFrom::Start(sitio))?;
    w.write_all(&e.cabecera())?;
    w.seek(SeekFrom::End(0))?;
    e.indice(sitio, indice);
    Ok(cabeza.len() as u64 + e.comp)
}

fn pasa(de: &mut impl Read, marcha: &Marcha, mut a: impl FnMut(&[u8]) -> io::Result<()>) -> Result<(), Fallo> {
    let mut b = vec![0; 256 << 10];
    loop {
        marcha.sigue()?;
        match de.read(&mut b) {
            Ok(0) => return Ok(()),
            Ok(n) => { a(&b[..n])?; marcha.bytes.fetch_add(n as u64, Relaxed); }
            Err(e) if e.kind() == io::ErrorKind::Interrupted => {}
            Err(e) => return Err(e.into()),
        }
    }
}
