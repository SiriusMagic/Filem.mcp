//! Motor de Filem. Kotlin hace las pantallas, los permisos y las reglas de rutas (`FileStore.file`); aquí se hace lo que
//! cuesta: leer carpetas, comparar contenidos, comprimir y extraer. No abre conexiones ni guarda nada por su cuenta.
//!
//! - [`arbol`]: listar, buscar, sumar por categoría y encontrar repetidos, con todos los núcleos.
//! - [`comprimir`]: ZIP en varios núcleos. [`pardeflate`] viene de rustyfiles (MIT).
//! - [`extraer`]: ver y extraer ZIP, 7z y TAR, sin salir nunca de la carpeta nueva y con topes.
//! - `puente`: lo que llama Kotlin (`data/Motor.kt`).

pub mod arbol;
pub mod comprimir;
pub mod extraer;
pub mod pardeflate;
mod hora;
mod puente;

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering::Relaxed};

/// Por qué no se pudo: un código que Kotlin convierte en `FileFailure`, y qué pasó.
#[derive(Debug)]
pub struct Fallo { pub codigo: &'static str, pub dice: String }

pub fn fallo<T>(codigo: &'static str, dice: impl Into<String>) -> Result<T, Fallo> { Err(Fallo { codigo, dice: dice.into() }) }

impl From<std::io::Error> for Fallo {
    fn from(e: std::io::Error) -> Self {
        // Un fallo nuestro que cruzó un lector ajeno: sale como entró.
        if let Some(f) = e.get_ref().and_then(|x| x.downcast_ref::<Fallo>()) { return Fallo { codigo: f.codigo, dice: f.dice.clone() } }
        let codigo = match e.kind() { std::io::ErrorKind::StorageFull => "NO_SPACE", _ => "IO_ERROR" };
        Fallo { codigo, dice: e.to_string() }
    }
}
impl std::fmt::Display for Fallo { fn fmt(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result { write!(f, "{}: {}", self.codigo, self.dice) } }
impl std::error::Error for Fallo {}
impl From<Fallo> for std::io::Error { fn from(f: Fallo) -> Self { std::io::Error::other(f) } }

/// Lo que se lleva hecho, y si la persona tocó «Cancelar».
#[derive(Default)]
pub struct Marcha { pub bytes: AtomicU64, pub de_bytes: AtomicU64, pub cosas: AtomicU64, pub de_cosas: AtomicU64, pub cancelada: AtomicBool }

impl Marcha {
    pub fn sigue(&self) -> Result<(), Fallo> { if self.cancelada.load(Relaxed) { fallo("CANCELLED", "Cancelled.") } else { Ok(()) } }
}
