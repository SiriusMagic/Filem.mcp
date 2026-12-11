package com.zirakusa.filem

import android.graphics.Region
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zirakusa.filem.ui.screens.SelectionHug
import com.zirakusa.filem.ui.screens.TopEndHugShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La esquina superior derecha del icono marcado se curva alrededor del check, sin tocarlo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelectHugTest {
    private val density = Density(1f)
    private val shape = TopEndHugShape(SelectionHug.Radius, 16.dp)

    private fun outline(side: Float, progress: Float = 1f) =
        TopEndHugShape(SelectionHug.Radius, 16.dp, progress).createOutline(Size(side, side), LayoutDirection.Ltr, density)

    private fun region(outline: Outline.Generic, side: Int) =
        Region().apply { setPath(outline.path.asAndroidPath(), Region(0, 0, side, side)) }

    @Test fun sinMarcarElIconoSoloRedondea() {
        val rounded = outline(100f, progress = 0f) as Outline.Rounded
        assertEquals(16f, rounded.roundRect.topRightCornerRadius.x, 0f)
        assertEquals(100f, rounded.roundRect.width, 0f)
    }

    @Test fun alMarcarElHuecoRodeaElCheckSinTocarlo() {
        val side = 100
        val generic = shape.createOutline(Size(100f, 100f), LayoutDirection.Ltr, density) as Outline.Generic
        val area = region(generic, side)
        val center = SelectionHug.Center.value
        val badge = SelectionHug.Badge.value / 2
        // El check entero (centro y sus cuatro puntos extremos) queda fuera de la foto…
        for ((dx, dy) in listOf(0f to 0f, badge to 0f, -badge to 0f, 0f to badge, 0f to -badge)) {
            assertFalse(area.contains((side - center + dx).toInt(), (center + dy).toInt()))
        }
        // …y la foto sigue alrededor: abajo a la izquierda del check, en el centro y en las otras esquinas.
        assertTrue(area.contains((side - center - badge - 6).toInt(), (center + badge + 6).toInt()))
        assertTrue(area.contains(50, 50))
        assertTrue(area.contains(10, 10))
        assertTrue(area.contains(10, 90))
        assertTrue(area.contains(90, 90))
    }

    @Test fun unIconoDiminutoSoloRedondeaSusEsquinas() {
        assertTrue(outline(40f) is Outline.Rounded)
        assertTrue(outline(64f) is Outline.Generic) // el icono de 64 dp de Filem sí tiene hueco
    }
}
