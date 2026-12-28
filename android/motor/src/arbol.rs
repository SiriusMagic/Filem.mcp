//! Leer carpetas. Las reglas de qué se ve son las de `FileStore`: ni enlaces, ni la carpeta de Filem, ni lo oculto (salvo
//! que se pida), ni, para una IA, las carpetas privadas de cada app.

use std::collections::{HashMap, HashSet};
use std::fs::{self, DirEntry, File};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering::Relaxed};

use rayon::prelude::*;
use sha2::{Digest, Sha256};
use unicode_normalization::{char::is_combining_mark, UnicodeNormalization};

use crate::{fallo, hora, Fallo, Marcha};

pub struct Sitio { pub raiz: PathBuf, pub ocultos: bool, pub vigilado: bool }

#[derive(Clone, Debug, PartialEq)]
pub struct Ficha { pub ruta: String, pub carpeta: bool, pub bytes: u64, pub ms: i64, pub dentro: u32 }

struct Hijo { nombre: String, entrada: DirEntry, carpeta: bool }

impl Sitio {
    fn en(&self, ruta: &str) -> PathBuf { if ruta.is_empty() { self.raiz.clone() } else { self.raiz.join(ruta) } }

    fn hijos(&self, ruta: &str) -> impl Iterator<Item = Hijo> + '_ {
        // Android/data y Android/obb: solo se llega a ellas desde una carpeta «Android» de la raíz.
        let privadas = self.vigilado && !ruta.contains('/') && misma(ruta, "android");
        let en_raiz = ruta.is_empty();
        fs::read_dir(self.en(ruta)).into_iter().flatten().flatten().filter_map(move |entrada| {
            let nombre = entrada.file_name().to_string_lossy().into_owned();
            if (en_raiz && nombre == ".filem") || (!self.ocultos && nombre.starts_with('.')) { return None }
            if privadas && (misma(&nombre, "data") || misma(&nombre, "obb")) { return None }
            let tipo = entrada.file_type().ok()?;
            if tipo.is_symlink() { return None }
            Some(Hijo { nombre, entrada, carpeta: tipo.is_dir() })
        })
    }

    fn ficha(&self, ruta: String, h: &Hijo) -> Option<Ficha> {
        let m = h.entrada.metadata().ok()?;
        let dentro = if h.carpeta { self.hijos(&ruta).count() as u32 } else { 0 };
        Some(Ficha { carpeta: h.carpeta, bytes: if h.carpeta { 0 } else { m.len() }, ms: m.modified().map(hora::ms).unwrap_or(0), dentro, ruta })
    }

    /// Lo que hay en una carpeta, sin orden.
    pub fn lista(&self, ruta: &str) -> Vec<Ficha> {
        let hijos: Vec<Hijo> = self.hijos(ruta).collect();
        hijos.par_iter().filter_map(|h| self.ficha(une(ruta, &h.nombre), h)).collect()
    }

    /// Cada archivo bajo [ruta]. No entra en la carpeta «Android» de la raíz. Deja de mirar tras [tope] cosas.
    fn recorre<T: Send>(&self, ruta: &str, vistos: &AtomicUsize, tope: usize, marcha: &Marcha, toma: &(impl Fn(&str, &Hijo) -> Option<T> + Sync)) -> Vec<T> {
        if marcha.sigue().is_err() { return Vec::new() }
        let (mut salen, mut carpetas) = (Vec::new(), Vec::new());
        for h in self.hijos(ruta) {
            if vistos.fetch_add(1, Relaxed) >= tope { return salen }
            let suya = une(ruta, &h.nombre);
            if h.carpeta { if !(ruta.is_empty() && h.nombre == "Android") { carpetas.push(suya) } } else if let Some(x) = toma(&suya, &h) { salen.push(x) }
        }
        let mas: Vec<Vec<T>> = carpetas.par_iter().map(|c| self.recorre(c, vistos, tope, marcha, toma)).collect();
        for x in mas { salen.extend(x) }
        salen
    }
}

fn une(ruta: &str, nombre: &str) -> String { if ruta.is_empty() { nombre.into() } else { format!("{ruta}/{nombre}") } }

/// El almacenamiento no distingue mayúsculas ni caracteres invisibles (`FileRules.same`).
fn misma(nombre: &str, propia: &str) -> bool {
    if nombre.is_ascii() { return nombre.bytes().filter(|b| !b.is_ascii_control()).map(|b| b.to_ascii_lowercase()).eq(propia.bytes()) }
    // Con algo raro se compara lo que se lee: letras y números, y nada más.
    let limpio: String = nombre.nfkc().flat_map(char::to_lowercase).map(|c| if c == 'ı' { 'i' } else { c }).filter(|c| c.is_alphanumeric() && !matches!(c, '\u{115F}' | '\u{1160}' | '\u{3164}' | '\u{FFA0}')).collect();
    limpio == propia
}

/// Minúsculas y sin tildes: «cancion» encuentra «Canción».
pub fn pliega(t: &str) -> String {
    if t.is_ascii() { return t.to_ascii_lowercase() }
    t.to_lowercase().nfd().filter(|c| !is_combining_mark(*c)).collect()
}

/// La extensión como la entiende `FileRules.category`.
fn extension(nombre: &str) -> Option<String> { nombre.rsplit_once('.').map(|(_, e)| e.to_lowercase()).filter(|e| !e.is_empty()) }

#[derive(Clone, Copy, PartialEq)]
pub enum Orden { Nuevos, Viejos, Grandes }

pub struct Filtro { pub palabras: String, pub extensiones: Option<HashSet<String>>, pub bytes: u64, pub desde: i64, pub hasta: i64, pub orden: Orden, pub cuantos: usize, pub tope: usize,
    /// Perdonar una falta en cada palabra larga («fatcura» encuentra «Factura»).
    pub parecidos: bool }

/// Si alguna palabra de [n] empieza por [p] con una letra de más, de menos, cambiada o dos seguidas al revés. Solo para
/// palabras de cuatro letras o más y sin cifras: en las cortas, los números y las fechas casi todo se parece.
fn parecida(n: &str, p: &str) -> bool {
    let p: Vec<char> = p.chars().collect();
    if p.len() < 4 || !p.iter().all(|c| c.is_alphabetic()) { return false }
    n.split(|c: char| !c.is_alphanumeric()).any(|w| {
        let w: Vec<char> = w.chars().collect();
        let i = p.iter().zip(&w).take_while(|(a, b)| a == b).count();
        let sigue = |de_w: usize, de_p: usize| de_w <= w.len() && w[de_w..].starts_with(&p[de_p.min(p.len())..]);
        i == p.len() || (i < w.len() && (sigue(i + 1, i + 1) || sigue(i + 1, i))) || sigue(i, i + 1)
            || (i + 1 < p.len() && i + 1 < w.len() && p[i] == w[i + 1] && p[i + 1] == w[i] && sigue(i + 2, i + 2))
    })
}

pub fn busca(s: &Sitio, bajo: &[String], f: &Filtro, marcha: &Marcha) -> Result<Vec<Ficha>, Fallo> {
    let plegado = pliega(&f.palabras);
    let palabras: Vec<&str> = plegado.split(' ').filter(|p| !p.trim().is_empty()).collect();
    let vistos = AtomicUsize::new(0);
    let mut salen = Vec::new();
    for b in bajo {
        salen.extend(s.recorre(b, &vistos, f.tope, marcha, &|ruta, h| {
            if let Some(e) = &f.extensiones { if !extension(&h.nombre).is_some_and(|x| e.contains(&x)) { return None } }
            if !palabras.is_empty() { let n = pliega(&h.nombre); if !palabras.iter().all(|p| n.contains(p) || (f.parecidos && parecida(&n, p))) { return None } }
            let m = h.entrada.metadata().ok()?;
            let ms = m.modified().map(hora::ms).unwrap_or(0);
            (m.is_file() && m.len() >= f.bytes && ms >= f.desde && ms <= f.hasta).then(|| Ficha { ruta: ruta.into(), carpeta: false, bytes: m.len(), ms, dentro: 0 })
        }));
    }
    marcha.sigue()?;
    salen.par_sort_unstable_by(|a, b| match f.orden { Orden::Nuevos => b.ms.cmp(&a.ms), Orden::Viejos => a.ms.cmp(&b.ms), Orden::Grandes => b.bytes.cmp(&a.bytes) }.then_with(|| a.ruta.cmp(&b.ruta)));
    salen.truncate(f.cuantos);
    Ok(salen)
}

/// Bytes y cantidad por grupo de extensiones (el primero que la tenga) y, al final, de todo.
pub fn suma(s: &Sitio, bajo: &[String], grupos: &[HashSet<String>]) -> Vec<(u64, u64)> {
    let grupo: HashMap<&str, usize> = grupos.iter().enumerate().rev().flat_map(|(i, g)| g.iter().map(move |e| (e.as_str(), i))).collect();
    let (vistos, marcha) = (AtomicUsize::new(0), Marcha::default());
    let mut total = vec![(0, 0); grupos.len() + 1];
    for b in bajo {
        for (g, bytes) in s.recorre(b, &vistos, usize::MAX, &marcha, &|_, h| {
            let g = extension(&h.nombre).and_then(|e| grupo.get(e.as_str()).copied());
            Some((g, h.entrada.metadata().ok()?.len()))
        }) {
            for i in g.into_iter().chain([grupos.len()]) { total[i].0 += bytes; total[i].1 += 1 }
        }
    }
    total
}

pub struct Repetidos { pub huella: [u8; 32], pub bytes: u64, pub fichas: Vec<Ficha> }

/// Lo primero que se lee de cada candidato: si ya ahí difieren, no hace falta leer el resto.
const PRINCIPIO: u64 = 64 * 1024;

/// Archivos con el mismo contenido: mismo tamaño, mismo principio y misma SHA-256 de todo.
pub fn repetidos(s: &Sitio, cuantos: usize, tope: usize, marcha: &Marcha) -> Result<Vec<Repetidos>, Fallo> {
    let vistos = AtomicUsize::new(0);
    let todos = s.recorre("", &vistos, tope, marcha, &|ruta, h| {
        let m = h.entrada.metadata().ok()?;
        (m.is_file() && m.len() > 0).then(|| Ficha { ruta: ruta.into(), carpeta: false, bytes: m.len(), ms: m.modified().map(hora::ms).unwrap_or(0), dentro: 0 })
    });
    let grupos: Vec<Vec<Ficha>> = agrupa(todos, |f| f.bytes).into_iter().map(|(_, g)| g).collect();
    marcha.de_cosas.store(grupos.iter().map(|g| g.len() as u64).sum(), Relaxed);
    let mut salen: Vec<Repetidos> = grupos.into_par_iter().map(|g| -> Result<Vec<Repetidos>, Fallo> {
        let (bytes, corto) = (g[0].bytes, g[0].bytes <= PRINCIPIO);
        let antes = g.len();
        let candidatos = huellas(s, g, PRINCIPIO, marcha)?;
        let iguales = agrupa(candidatos, |x| x.0);
        let quedan: usize = iguales.iter().map(|(_, g)| g.len()).sum();
        marcha.cosas.fetch_add((if corto { antes } else { antes - quedan }) as u64, Relaxed);
        let mut salen = Vec::new();
        for (h, g) in iguales {
            let g: Vec<Ficha> = g.into_iter().map(|x| x.1).collect();
            let g = if corto { vec![(h, g)] } else {
                let n = g.len() as u64;
                let r = agrupa(huellas(s, g, u64::MAX, marcha)?, |x| x.0).into_iter().map(|(h, g)| (h, g.into_iter().map(|x| x.1).collect())).collect();
                marcha.cosas.fetch_add(n, Relaxed);
                r
            };
            salen.extend(g.into_iter().map(|(huella, mut fichas)| { fichas.sort_by(|a: &Ficha, b| b.ms.cmp(&a.ms).then_with(|| a.ruta.cmp(&b.ruta))); Repetidos { huella, bytes, fichas } }));
        }
        Ok(salen)
    }).collect::<Result<Vec<_>, _>>()?.into_iter().flatten().collect();
    marcha.sigue()?;
    salen.sort_by_key(|r| (std::cmp::Reverse(r.bytes * (r.fichas.len() as u64 - 1)), r.fichas[0].ruta.clone()));
    salen.truncate(cuantos);
    Ok(salen)
}

/// Los grupos de dos o más.
fn agrupa<T, K: std::hash::Hash + Eq>(de: Vec<T>, clave: impl Fn(&T) -> K) -> Vec<(K, Vec<T>)> {
    let mut m: HashMap<K, Vec<T>> = HashMap::new();
    for x in de { m.entry(clave(&x)).or_default().push(x) }
    m.into_iter().filter(|(_, g)| g.len() > 1).collect()
}

/// Uno que no se puede leer no es copia de nada.
fn huellas(s: &Sitio, de: Vec<Ficha>, hasta: u64, marcha: &Marcha) -> Result<Vec<([u8; 32], Ficha)>, Fallo> {
    let r: Vec<_> = de.into_par_iter().filter_map(|f| huella(&s.en(&f.ruta), hasta, f.bytes, marcha).map(|h| (h, f))).collect();
    if marcha.sigue().is_err() { return fallo("CANCELLED", "Cancelled.") }
    Ok(r)
}

fn huella(de: &Path, hasta: u64, bytes: u64, marcha: &Marcha) -> Option<[u8; 32]> {
    let mut f = File::open(de).ok()?.take(hasta);
    let mut h = Sha256::new();
    let mut b = vec![0; PRINCIPIO as usize];
    let mut van = 0;
    loop {
        marcha.sigue().ok()?;
        match f.read(&mut b) { Ok(0) => break, Ok(n) => { h.update(&b[..n]); van += n as u64 }, Err(e) if e.kind() == std::io::ErrorKind::Interrupted => {}, Err(_) => return None }
    }
    // Cambió mientras se leía: ya no se sabe si es igual.
    (van == bytes.min(hasta)).then(|| h.finalize().into())
}

/// Todo lo que hay bajo [de], sin enlaces, cada carpeta antes de lo suyo. Para comprimir.
pub fn todo(de: &Path, nombre: &str, salen: &mut Vec<(String, PathBuf, bool)>, marcha: &Marcha) -> Result<(), Fallo> {
    let mut faltan = vec![(nombre.to_string(), de.to_path_buf())];
    while let Some((nombre, ruta)) = faltan.pop() {
        marcha.sigue()?;
        let tipo = fs::symlink_metadata(&ruta)?.file_type();
        if tipo.is_symlink() { continue }
        if tipo.is_dir() {
            let mut hijos = Vec::new();
            // Las privadas de otras apps (Android/data) no se dejan leer: se saltan.
            let dentro = match fs::read_dir(&ruta) { Err(e) if e.kind() == std::io::ErrorKind::PermissionDenied => continue, r => r? };
            for e in dentro { let e = e?; hijos.push((format!("{nombre}/{}", e.file_name().to_string_lossy()), e.path())) }
            hijos.sort_unstable_by(|a, b| b.cmp(a));
            faltan.extend(hijos);
        }
        if tipo.is_dir() || tipo.is_file() { salen.push((nombre, ruta, tipo.is_dir())) }
    }
    Ok(())
}
