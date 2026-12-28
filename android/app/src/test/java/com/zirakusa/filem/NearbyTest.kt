package com.zirakusa.filem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import com.zirakusa.filem.data.FileFailure
import com.zirakusa.filem.data.FileStore
import com.zirakusa.filem.data.NearbyList
import com.zirakusa.filem.data.Progress
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** «Enviar a otro teléfono»: what Stone Drop is told, what it may read, and that only ours gets it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NearbyTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val root get() = Environment.getExternalStorageDirectory()
    private val store get() = FileStore(root)
    private val list get() = Nearby.list(context)

    private class Line(val kind: String, val size: Long, val path: String, val uri: String?)

    @Before fun files() {
        // FileProvider remembers its folders for the whole process, and each test has its own storage.
        FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() }
        fun put(path: String, text: String) = File(root, path).run { parentFile!!.mkdirs(); writeText(text) }
        put("Viaje ñandú/día 1/foto 1+2 #3%.jpg", "foto")
        put("Viaje ñandú/día 1/vacío.txt", "")
        put("Viaje ñandú/🎉.txt", "fiesta")
        put("Viaje ñandú/.oculto", "x")
        File(root, "Viaje ñandú/carpeta vacía").mkdirs()
        put("A/IMG_1.jpg", "a"); put("B/IMG_1.jpg", "bb"); put("C/img_1.JPG", "ccc")
        put(".filem/trash/1-0001", "borrado")
    }

    private fun write(vararg paths: String, progress: Progress = Progress()) =
        NearbyList.write(store, paths.toList(), list, progress) { Nearby.uri(context, it) }
    private fun lines() = list.readLines().map { it.split('\t') }.map { p ->
        Line(p[0], p[2].toLong(), p[3].split('/').joinToString("/") { URLDecoder.decode(it, "UTF-8") }, p.getOrNull(4))
    }
    private fun refused(code: String, block: () -> Unit) {
        try { block(); fail("not refused") } catch (e: FileFailure) { assertEquals(code, e.code) }
        assertFalse("no list is left", list.exists())
    }

    @Test fun aFolderGoesWhole() {
        assertEquals(listOf(File(root, "Viaje ñandú")), write("Viaje ñandú"))
        val all = lines()
        assertEquals(setOf("Viaje ñandú", "Viaje ñandú/día 1", "Viaje ñandú/carpeta vacía"), all.filter { it.kind == "D" }.map { it.path }.toSet())
        assertEquals(setOf("Viaje ñandú/día 1/foto 1+2 #3%.jpg", "Viaje ñandú/día 1/vacío.txt", "Viaje ñandú/🎉.txt", "Viaje ñandú/.oculto"),
            all.filter { it.kind == "F" }.map { it.path }.toSet())
        assertEquals("Viaje ñandú", all.first().path)
        all.filter { it.kind == "F" }.forEach { l ->
            assertEquals(File(root, l.path).length(), l.size)
            assertEquals("the same address the provider gives", Nearby.uri(context, File(root, l.path)).toString(), l.uri)
            assertEquals(File(root, l.path).readText(), context.contentResolver.openInputStream(Uri.parse(l.uri))!!.reader().readText())
        }
    }

    @Test fun equalNamesAreToldApartAndNothingGoesTwice() {
        write("A/IMG_1.jpg", "B/IMG_1.jpg", "C/img_1.JPG", "Viaje ñandú", "Viaje ñandú/🎉.txt")
        val names = lines().map { it.path }
        assertEquals(listOf("IMG_1.jpg", "IMG_1 (1).jpg", "img_1 (2).JPG"), names.take(3))
        assertEquals(listOf(1L, 2L, 3L), lines().take(3).map { it.size })
        assertEquals(1, names.count { it.endsWith("🎉.txt") })
        assertEquals(names.size, names.map { it.lowercase() }.distinct().size)
    }

    @Test fun nothingOutsideNorTheTrash() {
        refused("BAD_PATH") { write("../otro") }
        refused("BAD_PATH") { write(".filem") }
        refused("BAD_PATH") { write(".filem/trash/1-0001") }
        refused("NOT_FOUND") { write("") } // the whole storage would carry the trash
        refused("NOT_FOUND") { write("No existe.txt") }
        refused("BAD_ARGUMENT") { write() }
        Files.createSymbolicLink(File(root, "A/enlace").toPath(), context.dataDir.toPath())
        write("A")
        assertEquals(listOf("A", "A/IMG_1.jpg"), lines().map { it.path })
        list.delete()
        refused("BAD_PATH") { write("A/enlace") }
    }

    @Test fun tooMuchOrCancelledLeavesNoList() {
        val many = List(NearbyList.MAX_CHOSEN + 1) { "A/$it.txt" }
        refused("TOO_MANY") { write(*many.toTypedArray()) }
        refused("CANCELLED") { write("Viaje ñandú", progress = Progress().apply { cancelled = true }) }
        assertNull(Nearby.problem(FileFailure("CANCELLED", "")))
        assertEquals(R.string.nearby_too_many, Nearby.problem(FileFailure("TOO_MANY", "")))
        assertEquals(R.string.nearby_failed, Nearby.problem(IllegalStateException()))
    }

    @Test fun onlyWhatWasChosenIsGranted() {
        val i = Nearby.intent(context, write("A", "B/IMG_1.jpg"))
        assertEquals(Nearby.DROP, i.`package`)
        val clip = i.clipData!!
        assertEquals(listOf("nearby/list.txt", "storage/A", "storage/B/IMG_1.jpg"),
            List(clip.itemCount) { clip.getItemAt(it).uri.pathSegments.joinToString("/") })
        assertEquals("read only", Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION, i.flags)
    }

    private fun install(name: String, signature: String, vararg actions: String) {
        val pm = shadowOf(context.packageManager)
        pm.installPackage(PackageInfo().apply {
            packageName = name; applicationInfo = ApplicationInfo().apply { packageName = name }
            @Suppress("DEPRECATION") signatures = arrayOf(Signature(signature))
        })
        val main = ComponentName(name, "$name.MainActivity")
        pm.addOrUpdateActivity(ActivityInfo().apply { packageName = name; this.name = main.className; exported = true; applicationInfo = ApplicationInfo().apply { packageName = name } })
        actions.forEach { pm.addIntentFilterForActivity(main, IntentFilter(it).apply { addCategory(Intent.CATEGORY_DEFAULT) }) }
    }

    @Test fun onlyOurStoneDropGetsTheFiles() {
        assertEquals(Nearby.Drop.MISSING, Nearby.drop(context))
        assertFalse(Nearby.openStore(context))
        install(context.packageName, "aa")
        install(Nearby.DROP, "bb", Nearby.ACTION)
        assertEquals(Nearby.Drop.FOREIGN, Nearby.drop(context))
        install(Nearby.DROP, "aa", Nearby.ACTION)
        assertEquals(Nearby.Drop.READY, Nearby.drop(context))
        install(Nearby.STORE, "bb")
        assertFalse("a Tienda that is not ours is not opened", Nearby.openStore(context))
    }

    /** The reason Stone Drop does the sending: Filem must never gain the network by accident. */
    @Test fun filemHasNoNetworkPermission() {
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertNotNull(asked)
        assertTrue(asked!!.none { it.startsWith("android.permission.INTERNET") || "WIFI" in it || "NETWORK_STATE" in it })
    }
}
