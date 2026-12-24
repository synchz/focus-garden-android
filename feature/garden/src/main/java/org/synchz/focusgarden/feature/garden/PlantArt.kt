package org.synchz.focusgarden.feature.garden

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import org.synchz.focusgarden.core.domain.GardenPlant
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.core.domain.PlantStage

/** Colors of the plant drawings, taken from Material theme roles so both themes work. */
@Immutable
internal data class PlantPalette(
    val soil: Color,
    val stem: Color,
    val leaf: Color,
    val leafAlt: Color,
    val canopyBack: Color,
    val seed: Color,
) {
    companion object {
        @Composable
        @ReadOnlyComposable
        fun fromTheme(): PlantPalette {
            val scheme = MaterialTheme.colorScheme
            return PlantPalette(
                soil = scheme.outlineVariant,
                stem = scheme.secondary,
                leaf = scheme.primary,
                leafAlt = scheme.tertiary,
                canopyBack = scheme.primaryContainer,
                seed = scheme.secondary,
            )
        }
    }
}

/**
 * Draws one plant. Purely decorative: the cell around it carries the description.
 *
 * Everything that varies between plants comes from the [GardenPlant] (stage, variant, offset),
 * so the same session always looks the same. [swayDegrees] is read only while drawing, so a sway
 * animation redraws without recomposing; it is zero with reduced motion. One [Path] is cached per
 * plant and rewound for each leaf, which removes the per-frame [Path] allocations that drawing
 * used to make.
 */
@Composable
internal fun PlantArt(
    plant: GardenPlant,
    palette: PlantPalette,
    modifier: Modifier = Modifier,
    swayDegrees: () -> Float = { 0f },
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val leafPath = Path()
            onDrawBehind { drawPlant(plant, palette, swayDegrees(), leafPath) }
        },
    )
}

private fun DrawScope.drawPlant(plant: GardenPlant, palette: PlantPalette, swayDegrees: Float, leafPath: Path) {
    val nudge = size.width / 2f * plant.offsetPercent / 100f
    val ground = Offset(size.width / 2f + nudge, size.height * GROUND)
    translate(left = nudge) {
        drawMound(palette.soil, widthFraction = if (plant.stage == PlantStage.SEED) 0.62f else 0.5f)
    }
    val leaf = if (plant.variant % 2 == 0) palette.leaf else palette.leafAlt
    // Variants differ in height, so a row of the same stage is not a row of copies.
    val heightScale = 1f - plant.variant * HEIGHT_STEP
    rotate(degrees = swayDegrees, pivot = ground) {
        when (plant.stage) {
            PlantStage.SEED -> drawSeed(ground, palette, leaf, plant.variant, leafPath)
            PlantStage.SPROUT -> drawSprout(ground, palette.stem, leaf, heightScale, leafPath)
            PlantStage.SAPLING -> drawSapling(ground, palette.stem, leaf, heightScale, plant.variant, leafPath)
            PlantStage.MATURE_TREE -> drawTree(ground, palette, leaf, heightScale, plant.variant)
        }
    }
}

/** An empty bed of soil with seed holes, for the empty garden. Decorative. */
@Composable
internal fun SeedBedArt(palette: PlantPalette, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val leafPath = Path()
            onDrawBehind { drawSeedBed(palette, leafPath) }
        },
    )
}

private fun DrawScope.drawSeedBed(palette: PlantPalette, leafPath: Path) {
    val bedTop = size.height * 0.45f
    drawRoundRect(
        color = palette.soil,
        topLeft = Offset(0f, bedTop),
        size = Size(size.width, size.height - bedTop),
        cornerRadius = CornerRadius(size.height * 0.12f),
    )
    val holes = 5
    val radius = size.height * 0.05f
    for (i in 0 until holes) {
        val x = size.width * (i + 0.5f) / holes
        drawCircle(palette.seed, radius = radius, center = Offset(x, bedTop + (size.height - bedTop) * 0.45f))
    }
    // One small shoot in the middle hole: the bed is ready, not barren.
    val middle = Offset(size.width / 2f, bedTop + (size.height - bedTop) * 0.45f)
    val tip = middle.copy(y = middle.y - size.height * 0.28f)
    drawLine(palette.stem, middle, tip, strokeWidth = size.height * 0.035f, cap = StrokeCap.Round)
    val length = size.height * 0.16f
    val width = size.height * 0.08f
    drawLeaf(tip, angle = -50f, length = length, width = width, color = palette.leaf, path = leafPath)
    drawLeaf(tip, angle = 50f, length = length, width = width, color = palette.leafAlt, path = leafPath)
}

private const val GROUND = 0.9f
private const val HEIGHT_STEP = 0.06f

/** Blossom positions on a canopy, as multiples of its radius. A constant, so drawing does not allocate this list per frame. */
private val BLOSSOMS = arrayOf(Offset(-0.6f, -0.1f), Offset(0.5f, -0.6f), Offset(0.1f, 0.3f))

private fun DrawScope.drawMound(color: Color, widthFraction: Float) {
    val width = size.width * widthFraction
    val height = size.height * 0.14f
    drawOval(
        color = color,
        topLeft = Offset((size.width - width) / 2f, size.height * GROUND - height / 2f),
        size = Size(width, height),
    )
}

private fun DrawScope.drawSeed(ground: Offset, palette: PlantPalette, leaf: Color, variant: Int, path: Path) {
    val w = size.width * 0.16f
    val h = size.height * 0.11f
    drawOval(
        color = palette.seed,
        topLeft = Offset(ground.x - w / 2f, ground.y - h * 0.95f),
        size = Size(w, h),
    )
    // Half the seeds show the first tip of a shoot.
    if (variant >= GardenRules.VARIANT_COUNT / 2) {
        val top = Offset(ground.x, ground.y - h * 0.9f)
        drawLeaf(top, angle = -20f, length = size.height * 0.12f, width = size.width * 0.06f, color = leaf, path = path)
    }
}

private fun DrawScope.drawSprout(ground: Offset, stem: Color, leaf: Color, heightScale: Float, path: Path) {
    val tip = Offset(ground.x, ground.y - size.height * 0.4f * heightScale)
    drawLine(stem, ground, tip, strokeWidth = size.width * 0.045f, cap = StrokeCap.Round)
    val length = size.width * 0.22f
    val width = size.width * 0.11f
    drawLeaf(tip, angle = -55f, length = length, width = width, color = leaf, path = path)
    drawLeaf(tip, angle = 55f, length = length, width = width, color = leaf, path = path)
}

private fun DrawScope.drawSapling(
    ground: Offset,
    stem: Color,
    leaf: Color,
    heightScale: Float,
    variant: Int,
    path: Path,
) {
    val height = size.height * 0.62f * heightScale
    val tip = Offset(ground.x, ground.y - height)
    drawLine(stem, ground, tip, strokeWidth = size.width * 0.055f, cap = StrokeCap.Round)
    val length = size.width * 0.2f
    val width = size.width * 0.1f
    // Pairs of leaves up the stem; odd variants have one pair more.
    val pairs = if (variant % 2 == 1) 3 else 2
    for (i in 0 until pairs) {
        val y = ground.y - height * (0.45f + 0.5f * i / pairs)
        drawLeaf(Offset(ground.x, y), angle = -60f, length = length, width = width, color = leaf, path = path)
        drawLeaf(Offset(ground.x, y), angle = 60f, length = length, width = width, color = leaf, path = path)
    }
    drawLeaf(tip, angle = 0f, length = length, width = width, color = leaf, path = path)
}

private fun DrawScope.drawTree(
    ground: Offset,
    palette: PlantPalette,
    leaf: Color,
    heightScale: Float,
    variant: Int,
) {
    val trunkTop = Offset(ground.x, ground.y - size.height * 0.42f * heightScale)
    drawLine(palette.stem, ground, trunkTop, strokeWidth = size.width * 0.09f, cap = StrokeCap.Round)
    val radius = size.width * 0.2f
    val center = trunkTop.copy(y = trunkTop.y - radius * 0.6f)
    drawCircle(palette.canopyBack, radius = radius * 1.15f, center = center.copy(y = center.y - radius * 0.2f))
    drawCircle(leaf, radius = radius, center = center.copy(x = center.x - radius * 0.7f))
    drawCircle(leaf, radius = radius, center = center.copy(x = center.x + radius * 0.7f))
    drawCircle(leaf, radius = radius * 1.05f, center = center.copy(y = center.y - radius * 0.65f))
    // Some trees carry blossoms, placed by variant so they never move between frames.
    if (variant >= GardenRules.VARIANT_COUNT / 2) {
        val dot = radius * 0.16f
        for (blossom in BLOSSOMS) {
            drawCircle(
                palette.canopyBack,
                radius = dot,
                center = Offset(center.x + blossom.x * radius, center.y + blossom.y * radius),
            )
        }
    }
}

/**
 * A pointed leaf starting at [base], pointing up and turned by [angle] degrees. [path] is a cached
 * scratch path: it is rewound and rebuilt here, so no path is allocated while drawing.
 */
private fun DrawScope.drawLeaf(base: Offset, angle: Float, length: Float, width: Float, color: Color, path: Path) {
    path.rewind()
    path.moveTo(base.x, base.y)
    path.quadraticTo(base.x - width, base.y - length / 2f, base.x, base.y - length)
    path.quadraticTo(base.x + width, base.y - length / 2f, base.x, base.y)
    path.close()
    rotate(degrees = angle, pivot = base) { drawPath(path, color) }
}
