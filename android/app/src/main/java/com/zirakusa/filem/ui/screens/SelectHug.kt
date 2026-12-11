package com.zirakusa.filem.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zirakusa.filem.ui.theme.FilemColors
import kotlin.math.sqrt

/** Medidas del check de selección sobre el icono de 64 dp: círculo de 20 dp con 3 dp de aire hasta el icono. */
internal object SelectionHug {
    val Badge = 20.dp
    val Gap = 3.dp
    val CheckIcon = 12.dp
    /** Radio del hueco: la mitad del check más el aire. */
    val Radius = Badge / 2 + Gap
    /** Centro del check medido desde la esquina superior derecha (en x y en y). */
    val Center = Radius * sqrt(2f)
}

/**
 * Icono cuya esquina superior derecha se curva hacia dentro alrededor del check. [progress] (0..1) abre el hueco; las
 * otras esquinas quedan redondas con [cornerRadius]. Si el icono es demasiado pequeño para el hueco, solo se redondea.
 */
internal class TopEndHugShape(private val hugRadius: Dp, private val cornerRadius: Dp, private val progress: Float = 1f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val cr = with(density) { cornerRadius.toPx() }
        val r = with(density) { hugRadius.toPx() } * progress.coerceIn(0f, 1f)
        val c = r * sqrt(2f)
        val d = 2f * c
        if (r < 0.5f || d + cr > minOf(w, h)) return Outline.Rounded(RoundRect(0f, 0f, w, h, CornerRadius(cr, cr)))
        val k = r * 0.70710678f
        // El hueco se dibuja como en la esquina superior izquierda y se refleja: x → w − x.
        fun x(v: Float) = w - v
        fun mirrored(rect: Rect) = Rect(w - rect.right, rect.top, w - rect.left, rect.bottom)
        val path = Path().apply {
            moveTo(x(0f), d)
            cubicTo(x(0f), d - r * 0.45f, x(c - k - r * 0.33f), c + k + r * 0.33f, x(c - k), c + k)
            arcTo(mirrored(Rect(c - r, c - r, c + r, c + r)), 45f, 180f, false)
            cubicTo(x(c + k + r * 0.33f), c - k - r * 0.33f, x(d - r * 0.45f), 0f, x(d), 0f)
            lineTo(cr, 0f)
            arcTo(Rect(0f, 0f, 2 * cr, 2 * cr), 270f, -90f, false)
            lineTo(0f, h - cr)
            arcTo(Rect(0f, h - 2 * cr, 2 * cr, h), 180f, -90f, false)
            lineTo(w - cr, h)
            arcTo(Rect(w - 2 * cr, h - 2 * cr, w, h), 90f, -90f, false)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Icono seleccionable: con [checked] nulo es el icono de siempre; si no, al marcarlo su esquina superior derecha abraza
 * el check y el borde del acento sigue esa curva. Sin marcar (mientras se selecciona) muestra el círculo vacío.
 */
@Composable internal fun HugIcon(checked: Boolean?, size: Dp, corner: Dp, modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit) {
    val progress by animateFloatAsState(if (checked == true) 1f else 0f, label = "hug")
    val shape = if (checked == null) RoundedCornerShape(corner) else TopEndHugShape(SelectionHug.Radius, corner, progress)
    Box(modifier.size(size)) {
        Box(Modifier.matchParentSize().clip(shape).background(FilemColors.Tile)
            .border(if (checked == true) 1.5.dp else 0.dp, if (checked == true) FilemColors.Accent else Color.Transparent, shape),
            contentAlignment = Alignment.Center, content = content)
        if (checked != null) SelectionCheck(checked, Modifier.align(Alignment.TopEnd)
            .offset(-(SelectionHug.Center - SelectionHug.Badge / 2), SelectionHug.Center - SelectionHug.Badge / 2))
    }
}

/** El círculo: relleno del acento con check al marcar; oscuro con borde blanco si no. */
@Composable internal fun SelectionCheck(checked: Boolean, modifier: Modifier = Modifier) {
    val fill by animateColorAsState(if (checked) FilemColors.Accent else Color.Black.copy(alpha = .42f), label = "fill")
    val edge by animateColorAsState(if (checked) FilemColors.Accent else Color.White.copy(alpha = .85f), label = "edge")
    Box(modifier.size(SelectionHug.Badge).clip(CircleShape).background(fill).border(1.5.dp, edge, CircleShape),
        contentAlignment = Alignment.Center) {
        if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(SelectionHug.CheckIcon), tint = FilemColors.OnAccent)
    }
}
