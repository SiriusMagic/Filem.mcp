//! El puente con Kotlin (`com.zirakusa.filem.data.Motor`). Los textos van en UTF-8, varios separados por un cero, y los
//! números en el orden de `ByteBuffer`. Cada respuesta empieza por 0, o por 1 con «código\0qué pasó».
#![allow(non_snake_case)]

use std::collections::HashSet;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::sync::{atomic::Ordering::Relaxed, mpsc, Once};
use std::time::Duration;

use jni::objects::{JByteArray, JClass, JObject, JValue};
use jni::sys::{jboolean, jbyteArray, jint, jlong};
use jni::JNIEnv;

use crate::{arbol::*, comprimir, extraer, fallo, Fallo, Marcha};

fn texto(env: &JNIEnv, b: &JByteArray) -> String { env.convert_byte_array(b).map(|b| String::from_utf8_lossy(&b).into_owned()).unwrap_or_default() }
fn textos(env: &JNIEnv, b: &JByteArray) -> Vec<String> { texto(env, b).split('\0').map(String::from).collect() }

fn responde(env: &mut JNIEnv, r: Result<Vec<u8>, Fallo>) -> jbyteArray {
    let b = match r { Ok(v) => v, Err(f) => [&[1], f.codigo.as_bytes(), &[0], f.dice.as_bytes()].concat() };
    env.byte_array_from_slice(&b).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut())
}

/// Hace el trabajo en otro hilo y, mientras, le cuenta a [progreso] cómo va. Un fallo del motor no cierra la app.
fn trabaja(env: &mut JNIEnv, progreso: &JObject, hace: impl FnOnce(&Marcha) -> Result<Vec<u8>, Fallo> + Send) -> jbyteArray {
    static UNA: Once = Once::new();
    UNA.call_once(|| { let _ = rayon::ThreadPoolBuilder::new().stack_size(8 << 20).build_global(); });
    let marcha = Marcha::default();
    let cuenta = |env: &mut JNIEnv, m: &Marcha| {
        if progreso.is_null() { return }
        let v = [&m.bytes, &m.de_bytes, &m.cosas, &m.de_cosas].map(|x| JValue::Long(x.load(Relaxed) as i64));
        match env.call_method(progreso, "avance", "(JJJJ)Z", &v).and_then(|r| r.z()) {
            Ok(true) => {}
            Ok(false) => m.cancelada.store(true, Relaxed),
            Err(_) => { let _ = env.exception_clear(); m.cancelada.store(true, Relaxed) }
        }
    };
    cuenta(env, &marcha);
    let r = std::thread::scope(|s| {
        let (fin, espera) = mpsc::channel();
        let m = &marcha;
        let hilo = std::thread::Builder::new().stack_size(8 << 20).spawn_scoped(s, move || {
            let r = catch_unwind(AssertUnwindSafe(|| hace(m))).unwrap_or_else(|_| fallo("IO_ERROR", "The file is damaged."));
            let _ = fin.send(r);
        });
        if hilo.is_err() { return fallo("IO_ERROR", "Out of memory.") }
        loop {
            match espera.recv_timeout(Duration::from_millis(60)) {
                Ok(r) => return r,
                Err(mpsc::RecvTimeoutError::Timeout) => cuenta(env, m),
                Err(mpsc::RecvTimeoutError::Disconnected) => return fallo("IO_ERROR", "The engine stopped."),
            }
        }
    });
    // Con lo último, y sin que un «Cancelar» de ahora deshaga lo que ya está.
    cuenta(env, &marcha);
    responde(env, r)
}

fn pon_texto(a: &mut Vec<u8>, t: &str) { a.extend((t.len() as i32).to_be_bytes()); a.extend(t.as_bytes()) }
fn pon_ficha(a: &mut Vec<u8>, f: &Ficha) { a.push(f.carpeta as u8); a.extend(f.bytes.to_be_bytes()); a.extend(f.ms.to_be_bytes()); a.extend(f.dentro.to_be_bytes()); pon_texto(a, &f.ruta) }
fn fichas(v: &[Ficha]) -> Vec<u8> { let mut a = Vec::with_capacity(v.len() * 80 + 1); a.push(0); v.iter().for_each(|f| pon_ficha(&mut a, f)); a }

fn sitio(env: &JNIEnv, raiz: &JByteArray, modo: jint) -> Sitio { Sitio { raiz: PathBuf::from(texto(env, raiz)), ocultos: modo & 1 != 0, vigilado: modo & 2 != 0 } }
fn exts(t: &str) -> HashSet<String> { t.split(' ').filter(|x| !x.is_empty()).map(String::from).collect() }
fn topes(t: [jlong; 4]) -> extraer::Topes { extraer::Topes { cosas: t[0] as usize, bytes: t[1] as u64, veces: t[2] as u64, libres: t[3].max(0) as u64 } }

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_lista(mut env: JNIEnv, _: JClass, raiz: JByteArray, modo: jint, ruta: JByteArray) -> jbyteArray {
    let (s, r) = (sitio(&env, &raiz, modo), texto(&env, &ruta));
    trabaja(&mut env, &JObject::null(), move |_| Ok(fichas(&s.lista(&r))))
}

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_busca(mut env: JNIEnv, _: JClass, raiz: JByteArray, modo: jint, bajo: JByteArray, palabras: JByteArray, extensiones: JByteArray,
    con_ext: jboolean, bytes: jlong, desde: jlong, hasta: jlong, orden: jint, cuantos: jint, tope: jint, progreso: JObject) -> jbyteArray {
    let (s, b) = (sitio(&env, &raiz, modo), textos(&env, &bajo));
    let f = Filtro { palabras: texto(&env, &palabras), extensiones: (con_ext != 0).then(|| exts(&texto(&env, &extensiones))), bytes: bytes.max(0) as u64, desde, hasta,
        orden: match orden { 0 => Orden::Nuevos, 1 => Orden::Viejos, _ => Orden::Grandes }, cuantos: cuantos.max(0) as usize, tope: tope.max(0) as usize, parecidos: modo & 4 != 0 };
    trabaja(&mut env, &progreso, move |m| Ok(fichas(&busca(&s, &b, &f, m)?)))
}

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_suma(mut env: JNIEnv, _: JClass, raiz: JByteArray, modo: jint, bajo: JByteArray, grupos: JByteArray) -> jbyteArray {
    let (s, b, g) = (sitio(&env, &raiz, modo), textos(&env, &bajo), textos(&env, &grupos).iter().filter(|x| !x.is_empty()).map(|x| exts(x)).collect::<Vec<_>>());
    trabaja(&mut env, &JObject::null(), move |_| { let mut a = vec![0]; for (x, n) in suma(&s, &b, &g) { a.extend(x.to_be_bytes()); a.extend(n.to_be_bytes()) } Ok(a) })
}

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_repetidos(mut env: JNIEnv, _: JClass, raiz: JByteArray, modo: jint, cuantos: jint, tope: jint, progreso: JObject) -> jbyteArray {
    let s = sitio(&env, &raiz, modo);
    trabaja(&mut env, &progreso, move |m| {
        let mut a = vec![0];
        for r in repetidos(&s, cuantos.max(0) as usize, tope.max(0) as usize, m)? { a.extend(r.huella); a.extend((r.fichas.len() as i32).to_be_bytes()); r.fichas.iter().for_each(|f| pon_ficha(&mut a, f)) }
        Ok(a)
    })
}

/// [de] y [nombres], uno por uno.
#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_comprime(mut env: JNIEnv, _: JClass, de: JByteArray, nombres: JByteArray, a: JByteArray, nivel: jint, progreso: JObject) -> jbyteArray {
    let f: Vec<(PathBuf, String)> = textos(&env, &de).into_iter().map(PathBuf::from).zip(textos(&env, &nombres)).collect();
    let a = PathBuf::from(texto(&env, &a));
    trabaja(&mut env, &progreso, move |m| comprimir::comprime(&f, &a, nivel.clamp(0, 9) as u32, m).map(|_| vec![0]))
}

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_mira(mut env: JNIEnv, _: JClass, de: JByteArray, cosas: jlong, bytes: jlong, veces: jlong) -> jbyteArray {
    let (de, t) = (PathBuf::from(texto(&env, &de)), topes([cosas, bytes, veces, 0]));
    trabaja(&mut env, &JObject::null(), move |m| {
        let mut a = vec![0];
        for d in extraer::mira(&de, &t, m)? { a.push(d.carpeta as u8); for x in [d.bytes, d.comp, d.ms] { a.extend(x.to_be_bytes()) } pon_texto(&mut a, &d.nombre) }
        Ok(a)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_extrae(mut env: JNIEnv, _: JClass, de: JByteArray, a: JByteArray, cosas: jlong, bytes: jlong, veces: jlong, libres: jlong, progreso: JObject) -> jbyteArray {
    let (de, a, t) = (PathBuf::from(texto(&env, &de)), PathBuf::from(texto(&env, &a)), topes([cosas, bytes, veces, libres]));
    trabaja(&mut env, &progreso, move |m| extraer::extrae(&de, &a, &t, m).map(|_| vec![0]))
}

/// La regla de nombres del motor, para compararla con la de Kotlin.
#[no_mangle]
pub extern "system" fn Java_com_zirakusa_filem_data_Motor_segura(mut env: JNIEnv, _: JClass, nombre: JByteArray) -> jbyteArray {
    let n = texto(&env, &nombre);
    responde(&mut env, match extraer::segura(&n) { Some(r) => Ok([&[0], r.as_bytes()].concat()), None => fallo("UNSAFE_ENTRY", "") })
}
