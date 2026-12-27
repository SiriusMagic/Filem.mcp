//! Ver y extraer ZIP, 7z y TAR (solo, o con gz, bz2, xz o zst), y un archivo suelto en gz, bz2, xz o zst.
//!
//! Lo que viene de fuera no manda: cada nombre se limpia o se rechaza (`segura`), nunca se escribe sobre algo que ya esté,
//! los enlaces y aparatos de un TAR no se crean, y hay topes de cantidad, de tamaño, de lo que crece y de memoria.

use std::collections::HashSet;
use std::fs::{self, File, OpenOptions};
use std::io::{self, BufRead, BufReader, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::cell::Cell;
use std::rc::Rc;
use std::sync::{atomic::Ordering::Relaxed, Arc};

use rayon::prelude::*;
use zip::ZipArchive;

use crate::{fallo, hora, Fallo, Marcha};

/// Los de `ZipRules`.
#[derive(Clone, Copy)]
pub struct Topes { pub cosas: usize, pub bytes: u64, pub veces: u64, pub libres: u64 }

/// Por debajo de esto, da igual cuánto crezca.
const CRECE_LIBRE: u64 = 1 << 20;
/// La memoria de trabajo que puede pedir un archivo.
const MEMORIA: u64 = 256 << 20;

#[derive(Debug, PartialEq)]
pub struct Dentro { pub nombre: String, pub carpeta: bool, pub bytes: i64, pub comp: i64, pub ms: i64 }

#[derive(Clone, Copy, PartialEq, Debug)]
enum Capa { Nada, Gz, Bz2, Xz, Zst }
#[derive(PartialEq, Debug)]
enum Tipo { Zip, SieteZ, Tar(Capa), Suelto(Capa) }

fn tipo(nombre: &str) -> Option<Tipo> {
    let n = nombre.to_lowercase();
    for (fin, t) in [(".zip", Tipo::Zip), (".7z", Tipo::SieteZ), (".tar", Tipo::Tar(Capa::Nada)), (".tgz", Tipo::Tar(Capa::Gz)), (".tbz2", Tipo::Tar(Capa::Bz2)), (".tbz", Tipo::Tar(Capa::Bz2)), (".txz", Tipo::Tar(Capa::Xz)), (".tzst", Tipo::Tar(Capa::Zst))] {
        if n.ends_with(fin) { return Some(t) }
    }
    let (antes, c) = [(".gz", Capa::Gz), (".bz2", Capa::Bz2), (".xz", Capa::Xz), (".zst", Capa::Zst)].into_iter().find_map(|(f, c)| n.strip_suffix(f).map(|a| (a, c)))?;
    Some(if antes.ends_with(".tar") { Tipo::Tar(c) } else { Tipo::Suelto(c) })
}

/// La ruta limpia de una entrada, o nada si hay que rechazarla. La misma regla que `ZipRules.safeEntry` (lo comprueba una prueba).
pub fn segura(nombre: &str) -> Option<String> {
    let n = nombre.replace('\\', "/");
    let b = n.as_bytes();
    if n.contains('\0') || n.starts_with('/') || (b.len() > 1 && b[1] == b':' && b[0].is_ascii_alphabetic()) { return None }
    let partes: Vec<&str> = n.split('/').filter(|p| !p.is_empty() && *p != ".").collect();
    if partes.is_empty() || partes.contains(&"..") { return None }
    let limpias: Vec<String> = partes.iter().map(|p| {
        let q: String = p.chars().map(|c| if ":*?\"<>|;\t".contains(c) { '_' } else { c }).collect();
        // Los blancos de `trim()` en Kotlin.
        let q = q.trim_matches(|c: char| c.is_whitespace() && c != '\u{85}' || ('\u{1c}'..='\u{1f}').contains(&c));
        let q = if q.is_empty() { "_" } else { q };
        let mut fin = q.len().min(255);
        while !q.is_char_boundary(fin) { fin -= 1 }
        q[..fin].to_string()
    }).collect();
    (!limpias.iter().any(|p| p == "." || p == "..")).then(|| limpias.join("/"))
}

fn corto(n: &str) -> String { n.chars().take(80).collect() }

/// El archivo leído desde donde haga falta, por varios hilos a la vez y con un solo descriptor.
#[derive(Clone)]
struct Trozos { f: Arc<File>, en: u64, largo: u64 }
impl Trozos { fn abre(de: &Path) -> io::Result<Self> { let f = File::open(de)?; let largo = f.metadata()?.len(); Ok(Trozos { f: Arc::new(f), en: 0, largo }) } }
impl Read for Trozos {
    fn read(&mut self, b: &mut [u8]) -> io::Result<usize> { let n = std::os::unix::fs::FileExt::read_at(&*self.f, b, self.en)?; self.en += n as u64; Ok(n) }
}
impl Seek for Trozos {
    fn seek(&mut self, a: SeekFrom) -> io::Result<u64> {
        let p = match a { SeekFrom::Start(n) => Some(n), SeekFrom::End(n) => self.largo.checked_add_signed(n), SeekFrom::Current(n) => self.en.checked_add_signed(n) };
        self.en = p.ok_or(io::ErrorKind::InvalidInput)?;
        Ok(self.en)
    }
}

fn no_es<T>(que: &Path, por: impl std::fmt::Display) -> Result<T, Fallo> { fallo("NOT_A_ZIP", format!("«{}» is not a readable archive ({por}).", que.file_name().unwrap_or_default().to_string_lossy())) }
fn cifrado<T>() -> Result<T, Fallo> { fallo("ENCRYPTED", "The archive has a password.") }
fn muchas<T>(t: &Topes) -> Result<T, Fallo> { fallo("TOO_MANY_ENTRIES", format!("More than {} entries.", t.cosas)) }

fn de_zip(e: zip::result::ZipError) -> Fallo {
    match e {
        zip::result::ZipError::Io(e) => e.into(),
        zip::result::ZipError::InvalidPassword => Fallo { codigo: "ENCRYPTED", dice: "The archive has a password.".into() },
        e => Fallo { codigo: "IO_ERROR", dice: e.to_string() },
    }
}
fn de_7z(e: sevenz_rust2::Error) -> Fallo {
    use sevenz_rust2::Error as E;
    match e {
        E::Io(e, _) => e.into(),
        E::PasswordRequired | E::MaybeBadPassword(_) => Fallo { codigo: "ENCRYPTED", dice: "The archive has a password.".into() },
        E::UnsupportedCompressionMethod(m) if m.contains("AES") || m.contains("[6, 241, 7, 1]") => Fallo { codigo: "ENCRYPTED", dice: "The archive has a password.".into() },
        e => Fallo { codigo: "IO_ERROR", dice: e.to_string() },
    }
}

type Zip = ZipArchive<Trozos>;
fn abre_zip(de: &Path, t: &Topes) -> Result<Zip, Fallo> {
    let z = match ZipArchive::new(Trozos::abre(de)?) { Ok(z) => z, Err(e) => return no_es(de, e) };
    if z.len() > t.cosas { return muchas(t) }
    Ok(z)
}
fn abre_7z(de: &Path, t: &Topes) -> Result<sevenz_rust2::Archive, Fallo> {
    let a = match sevenz_rust2::Archive::open(de) { Ok(a) => a, Err(e) => { let f = de_7z(e); return if f.codigo == "ENCRYPTED" { Err(f) } else { no_es(de, f.dice) } } };
    if a.files.len() > t.cosas { return muchas(t) }
    for c in a.blocks.iter().flat_map(|b| &b.coders) {
        let p = c.properties();
        let pide = match c.encoder_method_id() {
            [6, 0xF1, 7, 1] => return cifrado(),
            [3, 1, 1] if p.len() >= 5 => u32::from_le_bytes([p[1], p[2], p[3], p[4]]) as u64,
            [0x21] if !p.is_empty() => if p[0] >= 40 { u32::MAX as u64 } else { (2 | (p[0] as u64 & 1)) << (p[0] / 2 + 11) },
            [3, 4, 1] if p.len() >= 5 => u32::from_le_bytes([p[1], p[2], p[3], p[4]]) as u64,
            _ => 0,
        };
        if pide > MEMORIA { return fallo("TOO_LARGE", "It needs too much memory to open.") }
    }
    Ok(a)
}

fn destapa(de: &Path, capa: Capa) -> Result<Box<dyn Read>, Fallo> {
    let f = BufReader::with_capacity(128 << 10, File::open(de)?);
    Ok(match capa {
        Capa::Nada => Box::new(f),
        Capa::Gz => Box::new(flate2::bufread::MultiGzDecoder::new(f)),
        Capa::Bz2 => Box::new(bzip2::bufread::MultiBzDecoder::new(f)),
        Capa::Xz => Box::new(lzma_rust2::XzReader::new_mem_limit(f, true, (MEMORIA >> 10) as u32)),
        Capa::Zst => match ruzstd::decoding::StreamingDecoder::new(f) { Ok(z) => Box::new(Zst(Some(z))), Err(e) => return no_es(de, e) },
    })
}

/// Un .zst puede traer varios tramos seguidos (los hacen los compresores en paralelo): se leen todos.
struct Zst(Option<ruzstd::decoding::StreamingDecoder<BufReader<File>, ruzstd::decoding::FrameDecoder>>);
impl Read for Zst {
    fn read(&mut self, b: &mut [u8]) -> io::Result<usize> {
        use ruzstd::decoding::StreamingDecoder;
        loop {
            let Some(z) = &mut self.0 else { return Ok(0) };
            let n = z.read(b)?;
            if n > 0 || b.is_empty() { return Ok(n) }
            if let (Some(a), Some(b)) = (z.decoder.get_checksum_from_data(), z.decoder.get_calculated_checksum()) { if a != b { return Err(io::ErrorKind::InvalidData.into()) } }
            let mut f = self.0.take().unwrap().into_inner();
            // Lo que haya después: otro tramo, o uno «que se salta» (0x184D2A5x y su largo).
            loop {
                if f.fill_buf()?.is_empty() { return Ok(0) }
                let mut m = [0; 4];
                f.read_exact(&mut m)?;
                if u32::from_le_bytes(m) & 0xFFFF_FFF0 == 0x184D_2A50 {
                    f.read_exact(&mut m)?;
                    f.seek_relative(u32::from_le_bytes(m) as i64)?;
                } else { f.seek_relative(-4)?; break }
            }
            self.0 = Some(StreamingDecoder::new(f).map_err(io::Error::other)?);
        }
    }
}

/// Cuenta lo que sale de un archivo que se lee de corrido: hay que pararlo aunque nada se escriba.
struct Vigila<'a, R> { r: R, van: u64, de: u64, t: Topes, marcha: &'a Marcha, rotulo: Rc<Cell<Option<u64>>> }
/// Lo que puede ocupar el rótulo de una entrada de TAR (nombre largo y atributos), que se lee entero en memoria.
const ROTULO: u64 = 4 << 20;
impl<R: Read> Read for Vigila<'_, R> {
    fn read(&mut self, b: &mut [u8]) -> io::Result<usize> {
        self.marcha.sigue()?;
        let n = self.r.read(b)?;
        self.van += n as u64;
        if let Some(x) = self.rotulo.get() {
            if x + n as u64 > ROTULO { return Err(Fallo { codigo: "TOO_LARGE", dice: "It needs too much memory to open.".into() }.into()) }
            self.rotulo.set(Some(x + n as u64));
        }
        // Un TAR lleva además su relleno.
        if self.van > self.t.bytes + (self.t.cosas as u64) * 2048 { return Err(Fallo { codigo: "TOO_LARGE", dice: "It would unpack to more than allowed.".into() }.into()) }
        crece(self.van, self.de, self.t.veces, "")?;
        Ok(n)
    }
}
fn crece(van: u64, comp: u64, veces: u64, que: &str) -> Result<(), Fallo> {
    if van > CRECE_LIBRE && van / comp.max(1) > veces { return fallo("ZIP_BOMB", format!("«{}» grows too much.", corto(que))) }
    Ok(())
}

/// Cada archivo y carpeta de un TAR. Los enlaces y lo demás no son archivos: no salen.
fn cada_tar(de: &Path, capa: Capa, t: &Topes, marcha: &Marcha, mut toma: impl FnMut(Dentro, &mut dyn Read) -> Result<(), Fallo>) -> Result<(), Fallo> {
    let largo = fs::metadata(de)?.len();
    let rotulo = Rc::new(Cell::new(Some(0)));
    let mut a = tar::Archive::new(Vigila { r: destapa(de, capa)?, van: 0, de: largo, t: *t, marcha, rotulo: rotulo.clone() });
    let (mut n, mut raras) = (0, 0);
    for e in a.entries()? {
        let mut e = match e { Ok(e) => e, Err(e) => { let f = Fallo::from(e); return if n + raras == 0 && f.codigo == "IO_ERROR" { no_es(de, f.dice) } else { Err(f) } } };
        let tipo = e.header().entry_type();
        if tipo.is_gnu_sparse() { return fallo("IO_ERROR", "This kind of TAR (sparse files) is not supported.") }
        rotulo.set(None);
        if !(tipo.is_file() || tipo.is_dir() || tipo.is_contiguous()) {
            raras += 1;
            if raras > t.cosas { return muchas(t) }
            io::copy(&mut e, &mut io::sink())?; rotulo.set(Some(0));
            continue
        }
        n += 1;
        if n > t.cosas { return muchas(t) }
        let nombre = String::from_utf8_lossy(&e.path_bytes()).into_owned();
        let d = Dentro { carpeta: tipo.is_dir() || nombre.ends_with('/'), nombre, bytes: e.size() as i64, comp: -1, ms: e.header().mtime().map(|s| s.min(1 << 40) as i64 * 1000).unwrap_or(-1) };
        toma(d, &mut e)?;
        io::copy(&mut e, &mut io::sink())?; rotulo.set(Some(0));
    }
    Ok(())
}

fn nombre_suelto(de: &Path) -> String { de.file_stem().map(|s| s.to_string_lossy().into_owned()).filter(|s| !s.is_empty()).unwrap_or("archivo".into()) }

fn que_tipo(de: &Path) -> Result<Tipo, Fallo> { match tipo(&de.file_name().unwrap_or_default().to_string_lossy()) { Some(t) => Ok(t), None => fallo("NOT_A_ZIP", "Only ZIP, 7z and TAR files can be opened.") } }

fn hora_zip<R: Read>(e: &zip::read::ZipFile<R>) -> i64 {
    for x in e.extra_data_fields() { if let zip::ExtraField::ExtendedTimestamp(t) = x { if let Some(s) = t.mod_time() { return s as i32 as i64 * 1000 } } }
    e.last_modified().and_then(|d| hora::de_pared(d.year(), d.month(), d.day(), d.hour(), d.minute(), d.second())).unwrap_or(-1)
}
fn hora_7z(e: &sevenz_rust2::ArchiveEntry) -> i64 { if e.has_last_modified_date { hora::ms(e.last_modified_date.into()) } else { -1 } }

pub fn mira(de: &Path, t: &Topes, marcha: &Marcha) -> Result<Vec<Dentro>, Fallo> {
    marcha.sigue()?;
    match que_tipo(de)? {
        Tipo::Zip => {
            let mut z = abre_zip(de, t)?;
            (0..z.len()).map(|i| { let e = z.by_index_raw(i).map_err(de_zip)?; Ok(Dentro { nombre: e.name().map_err(de_zip)?.into_owned(), carpeta: e.is_dir(), bytes: e.size() as i64, comp: e.compressed_size() as i64, ms: hora_zip(&e) }) }).collect()
        }
        Tipo::SieteZ => Ok(abre_7z(de, t)?.files.iter().filter(|e| !e.is_anti_item).map(|e| Dentro { nombre: e.name.clone(), carpeta: e.is_directory, bytes: e.size as i64, comp: -1, ms: hora_7z(e) }).collect()),
        Tipo::Tar(c) => { let mut v = Vec::new(); cada_tar(de, c, t, marcha, |d, _| { v.push(d); Ok(()) })?; Ok(v) }
        Tipo::Suelto(c) => { if let Err(e) = destapa(de, c)?.read(&mut [0; 1]) { return no_es(de, e) } Ok(vec![Dentro { nombre: nombre_suelto(de), carpeta: false, bytes: -1, comp: fs::metadata(de)?.len() as i64, ms: -1 }]) }
    }
}

/// La carpeta nueva donde cae todo.
struct Destino<'a> { base: &'a Path, t: Topes, marcha: &'a Marcha }

impl Destino<'_> {
    fn ruta(&self, nombre: &str) -> Result<PathBuf, Fallo> {
        match segura(nombre) { Some(r) => Ok(self.base.join(r)), None => fallo("UNSAFE_ENTRY", format!("«{}» would leave the folder.", corto(nombre))) }
    }
    fn carpeta(&self, ruta: &Path) -> Result<(), Fallo> { fs::create_dir_all(ruta)?; self.marcha.cosas.fetch_add(1, Relaxed); Ok(()) }

    /// [comp]: lo que ocupaba, para saber si crece demasiado.
    fn archivo(&self, ruta: &Path, r: &mut (impl Read + ?Sized), comp: Option<u64>, ms: i64) -> Result<(), Fallo> {
        if let Some(p) = ruta.parent() { fs::create_dir_all(p)? }
        let mut f = nuevo(ruta)?;
        let (mut b, mut van) = (vec![0; 128 << 10], 0);
        loop {
            self.marcha.sigue()?;
            let n = match r.read(&mut b) { Ok(0) => break, Ok(n) => n, Err(e) if e.kind() == io::ErrorKind::Interrupted => continue, Err(e) => return Err(e.into()) };
            van += n as u64;
            if let Some(c) = comp { crece(van, c, self.t.veces, &ruta.file_name().unwrap_or_default().to_string_lossy())? }
            let total = self.marcha.bytes.fetch_add(n as u64, Relaxed) + n as u64;
            if total > self.t.bytes { return fallo("TOO_LARGE", "It would unpack to more than allowed.") }
            if total > self.t.libres { return fallo("NO_SPACE", "Not enough free space.") }
            f.write_all(&b[..n])?;
        }
        if ms > 0 { let _ = f.set_modified(hora::de_ms(ms)); }
        self.marcha.cosas.fetch_add(1, Relaxed);
        Ok(())
    }
    fn promete(&self, bytes: u64, cosas: usize) -> Result<(), Fallo> {
        if bytes > self.t.bytes { return fallo("TOO_LARGE", "It would unpack to more than allowed.") }
        if bytes > self.t.libres { return fallo("NO_SPACE", "Not enough free space.") }
        self.marcha.de_bytes.store(bytes, Relaxed); self.marcha.de_cosas.store(cosas as u64, Relaxed);
        Ok(())
    }
}

fn numerada(ruta: &Path, n: usize) -> PathBuf {
    if n == 0 { return ruta.to_path_buf() }
    let nombre = ruta.file_name().unwrap_or_default().to_string_lossy();
    let punto = nombre.rfind('.').filter(|p| *p > 0).unwrap_or(nombre.len());
    ruta.with_file_name(format!("{} ({n}){}", &nombre[..punto], &nombre[punto..]))
}
/// Nunca sobre algo que ya esté: «a.txt», «a (1).txt»…
fn nuevo(ruta: &Path) -> Result<File, Fallo> {
    for n in 0..100_000 {
        match OpenOptions::new().write(true).create_new(true).open(numerada(ruta, n)) { Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}, r => return Ok(r?) }
    }
    fallo("IO_ERROR", "Too many files with the same name.")
}

/// Extrae [de] en [a], una carpeta que acaba de crear quien llama (y que borra si esto falla).
pub fn extrae(de: &Path, a: &Path, t: &Topes, marcha: &Marcha) -> Result<(), Fallo> {
    marcha.sigue()?;
    let d = Destino { base: a, t: *t, marcha };
    let largo = fs::metadata(de)?.len();
    match que_tipo(de)? {
        Tipo::Zip => {
            let mut z = abre_zip(de, t)?;
            let (mut promete, mut plan, mut hay) = (0u64, Vec::new(), HashSet::new());
            // Primero se miran todos los nombres: si uno es malo, no se escribe nada.
            for i in 0..z.len() {
                let e = z.by_index_raw(i).map_err(de_zip)?;
                if e.encrypted() { return cifrado() }
                promete = promete.saturating_add(e.size());
                let ruta = d.ruta(&e.name().map_err(de_zip)?)?;
                if e.is_dir() { plan.push((i, ruta, true)); continue }
                // Los repetidos se numeran por su orden, no por qué hilo llega antes.
                let ruta = (0..).map(|n| numerada(&ruta, n)).find(|r| hay.insert(r.to_string_lossy().to_lowercase())).unwrap_or(ruta);
                plan.push((i, ruta, false));
            }
            d.promete(promete, plan.len())?;
            for (_, r, _) in plan.iter().filter(|p| p.2) { d.carpeta(r)? }
            plan.par_iter().filter(|p| !p.2).try_for_each_init(|| z.clone(), |z, (i, ruta, _)| {
                let mut e = z.by_index(*i).map_err(de_zip)?;
                let (comp, ms) = (e.compressed_size(), hora_zip(&e));
                d.archivo(ruta, &mut e, Some(comp), ms)
            })
        }
        Tipo::SieteZ => {
            let ar = abre_7z(de, t)?;
            for e in &ar.files { d.ruta(&e.name)?; }
            d.promete(ar.files.iter().fold(0, |s, e| s.saturating_add(e.size)), ar.files.len())?;
            crece(ar.files.iter().fold(0, |s, e| s.saturating_add(e.size)), largo, t.veces, "")?;
            let mut r = sevenz_rust2::ArchiveReader::from_archive(ar, BufReader::with_capacity(128 << 10, File::open(de)?), sevenz_rust2::Password::empty());
            r.set_thread_count(1); // con más, LZMA2 reparte memoria sin tope
            let mut malo = None;
            let fin = r.for_each_entries(|e, r| {
                if e.is_anti_item { return Ok(true) }
                let hecho = d.ruta(&e.name).and_then(|ruta| if e.is_directory { d.carpeta(&ruta) } else { d.archivo(&ruta, r, None, hora_7z(e)) });
                Ok(match hecho { Ok(()) => true, Err(f) => { malo = Some(f); false } })
            });
            if let Some(f) = malo { return Err(f) }
            fin.map_err(de_7z)
        }
        Tipo::Tar(c) => {
            let quedan = d.t.libres;
            cada_tar(de, c, t, marcha, |x, r| {
                let ruta = d.ruta(&x.nombre)?;
                if x.carpeta { return d.carpeta(&ruta) }
                if x.bytes as u64 > quedan { return fallo("NO_SPACE", "Not enough free space.") }
                d.archivo(&ruta, r, None, x.ms)
            })
        }
        Tipo::Suelto(c) => { let n = nombre_suelto(de); d.archivo(&d.ruta(&n)?, &mut destapa(de, c)?, Some(largo), -1) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn lo_que_crece_demasiado() {
        let malo = |van, comp| crece(van, comp, 200, "x").is_err();
        assert!(!malo(500_000, 10)); // lo pequeño puede comprimirse mucho
        assert!(!malo(10_000_000, 1_000_000)); // 10×: normal
        assert!(malo(300_000_000, 1_000_000)); // 300×: una bomba
        assert!(malo(2_000_000, 0)); // sin saber lo que ocupaba, pasado 1 MiB
    }
}
