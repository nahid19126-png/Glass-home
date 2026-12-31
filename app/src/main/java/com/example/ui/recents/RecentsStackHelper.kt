package com.example.ui.recents

import android.content.Context
import android.graphics.Canvas
import android.util.DisplayMetrics
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.EdgeEffect
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.example.model.RecentsLayoutMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Continuous GPU-composited physics & 2-focus depth engine for the Recent Apps Stack deck.
 * - Right/center focus hero slot (offset = 0, scale = 1.0, highest z-order)
 * - Reverse horizontal LinearLayoutManager puts most recent app (pos 0) on the right hero slot,
 *   with preceding history cards fanning smoothly to the left (just like reference 40061.mp4 / 40063.jpg).
 * - Exact bidirectional 2-focus blur-to-sharp rule:
 *   Only the 2 cards in the active focus pair (offset in [-1.02, 0.08]) stay crisp/sharp (blur = 0);
 *   cards behind (-2, -3, ...) and cards gliding past (+1) blur & dim smoothly with dragOffset.
 * - Dynamic header right-edge clipping guarantees app headers (e.g. Messages / Clock) NEVER collide.
 * - Zero per-frame allocations inside onScrolled and childDrawingOrderCallback.
 */
class RecentsStackHelper(
    private val context: Context,
    private val recyclerView: RecyclerView,
    private val adapter: RecentsAdapter,
    private val onScrollIdleVisiblePackages: (Set<String>) -> Unit = {},
    private val onItemDismissed: (Int) -> Unit
) {

    private var currentMode = RecentsLayoutMode.STACK
    private var durationScale = 1.0f
    private var pagerSnapHelper: PagerSnapHelper? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private val springInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    // Reusable per-frame buffers (zero GC allocation during drag/fling)
    private var drawOrderBuffer: IntArray = IntArray(0)
    private var drawOrderZ: FloatArray = FloatArray(0)
    private var pairDistBuffer: FloatArray = FloatArray(0)
    private var visualLeftBuffer: FloatArray = FloatArray(0)
    private var visualScaleBuffer: FloatArray = FloatArray(0)
    private var visualZBuffer: FloatArray = FloatArray(0)

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            applyScrollTransforms()
        }

        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                val visible = mutableSetOf<String>()
                for (i in 0 until rv.childCount) {
                    val child = rv.getChildAt(i) ?: continue
                    val pos = rv.getChildAdapterPosition(child)
                    adapter.getItemAt(pos)?.packageName?.let { visible.add(it) }
                }
                onScrollIdleVisiblePackages(visible)
            }
        }
    }

    fun setAnimationDurationScale(scale: Float) {
        durationScale = scale.coerceIn(0.4f, 1.5f)
    }

    init {
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.edgeEffectFactory = RubberBandEdgeEffectFactory()
        recyclerView.setChildDrawingOrderCallback { childCount, i ->
            if (currentMode != RecentsLayoutMode.STACK || childCount <= 1) {
                return@setChildDrawingOrderCallback i
            }
            ensureBuffers(childCount)
            for (idx in 0 until childCount) {
                drawOrderBuffer[idx] = idx
                drawOrderZ[idx] = recyclerView.getChildAt(idx)?.translationZ ?: 0f
            }
            // Insertion sort ascending by translationZ so active hero card draws last (on top)
            for (a in 1 until childCount) {
                val keyIdx = drawOrderBuffer[a]
                val keyZ = drawOrderZ[keyIdx]
                var b = a - 1
                while (b >= 0 && drawOrderZ[drawOrderBuffer[b]] > keyZ) {
                    drawOrderBuffer[b + 1] = drawOrderBuffer[b]
                    b--
                }
                drawOrderBuffer[b + 1] = keyIdx
            }
            drawOrderBuffer[i]
        }
    }

    private fun ensureBuffers(size: Int) {
        if (drawOrderBuffer.size < size) {
            drawOrderBuffer = IntArray(size)
            drawOrderZ = FloatArray(size)
            pairDistBuffer = FloatArray(size)
            visualLeftBuffer = FloatArray(size)
            visualScaleBuffer = FloatArray(size)
            visualZBuffer = FloatArray(size)
        }
    }

    fun applyLayoutMode(mode: RecentsLayoutMode) {
        currentMode = mode
        pagerSnapHelper?.attachToRecyclerView(null)
        pagerSnapHelper = null

        itemTouchHelper?.attachToRecyclerView(null)
        itemTouchHelper = null
        recyclerView.translationX = 0f

        when (mode) {
            RecentsLayoutMode.VERTICALLY -> {
                val hPad = (16f * context.resources.displayMetrics.density).toInt()
                recyclerView.setPadding(hPad, hPad / 2, hPad, hPad * 4)
                recyclerView.layoutManager = GridLayoutManager(context, 2)
                attachSwipeToDismiss(ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
            }
            RecentsLayoutMode.HORIZONTALLY -> {
                val sidePad = (recyclerView.width * 0.16f).toInt().coerceAtLeast(
                    (52f * context.resources.displayMetrics.density).toInt()
                )
                recyclerView.setPadding(sidePad, 0, sidePad, 0)
                recyclerView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                pagerSnapHelper = createVelocitySnapHelper().also { it.attachToRecyclerView(recyclerView) }
                attachSwipeToDismiss(ItemTouchHelper.UP)
            }
            RecentsLayoutMode.STACK -> {
                val density = context.resources.displayMetrics.density
                val rvW = recyclerView.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
                val cardW = (rvW * 0.69f).coerceIn(232f * density, 364f * density)
                val focusX = getFocusAnchorX(rvW.toFloat())
                // Pad right side so adapter position 0 (most recent app) rests directly on the right/center hero slot
                val endPad = (rvW - focusX - cardW * 0.5f).toInt().coerceAtLeast((10f * density).toInt())
                val startPad = (rvW * 0.28f).toInt().coerceAtLeast((84f * density).toInt())
                recyclerView.setPadding(startPad, 0, endPad, 0)
                recyclerView.layoutManager = LinearLayoutManager(
                    context,
                    LinearLayoutManager.HORIZONTAL,
                    true // Reverse: newest app (index 0) sits front-right, older cards fan cleanly to the left
                )
                pagerSnapHelper = createVelocitySnapHelper().also { it.attachToRecyclerView(recyclerView) }
                attachSwipeToDismiss(ItemTouchHelper.UP)
            }
            RecentsLayoutMode.SLIDE -> {
                val sidePad = (recyclerView.width * 0.14f).toInt().coerceAtLeast(
                    (44f * context.resources.displayMetrics.density).toInt()
                )
                recyclerView.setPadding(sidePad, 0, sidePad, 0)
                recyclerView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                pagerSnapHelper = createVelocitySnapHelper().also { it.attachToRecyclerView(recyclerView) }
                attachSwipeToDismiss(ItemTouchHelper.UP)
            }
        }

        recyclerView.post {
            if (adapter.itemCount > 0 && currentMode == RecentsLayoutMode.STACK) {
                recyclerView.scrollToPosition(0)
            }
            applyScrollTransforms()
        }
    }

    /**
     * True when the card sits in the active/focused hero slot.
     */
    fun isCardFocused(cardView: View): Boolean {
        if (currentMode == RecentsLayoutMode.VERTICALLY) return true
        val rvW = recyclerView.width.toFloat()
        if (rvW <= 0f) return true
        val focusX = getFocusAnchorX(rvW)
        val childCenter = (cardView.left + cardView.right) * 0.5f
        val norm = abs(childCenter - focusX) / (rvW * 0.42f)
        return norm <= 0.30f
    }

    /**
     * Smoothly glides a tapped peeking card into the active hero slot.
     */
    fun focusCard(position: Int) {
        if (position == RecyclerView.NO_POSITION || position < 0 || position >= adapter.itemCount) return
        val scroller = createSmoothScroller(context)
        scroller.targetPosition = position
        recyclerView.layoutManager?.startSmoothScroll(scroller)
    }

    fun applyScrollTransforms() {
        val childCount = recyclerView.childCount
        if (childCount == 0) return

        val rvW = recyclerView.width.toFloat()
        val density = context.resources.displayMetrics.density
        val focusX = getFocusAnchorX(rvW)
        ensureBuffers(childCount)

        // Pass 1: find the 2 closest cards to the active focus pair center (-0.50)
        var bestDist0 = Float.MAX_VALUE
        var bestDist1 = Float.MAX_VALUE
        if (currentMode == RecentsLayoutMode.STACK && rvW > 0f) {
            for (i in 0 until childCount) {
                val child = recyclerView.getChildAt(i) ?: continue
                val cardW = child.width.toFloat().coerceAtLeast(1f)
                val stepSpan = (cardW + 4f * density).coerceAtLeast(rvW * 0.48f)
                val childCenter = (child.left + child.right) * 0.5f
                val offset = (childCenter - focusX) / stepSpan
                val pairDist = abs(offset + 0.50f)
                pairDistBuffer[i] = pairDist
                if (pairDist < bestDist0) {
                    bestDist1 = bestDist0
                    bestDist0 = pairDist
                } else if (pairDist < bestDist1) {
                    bestDist1 = pairDist
                }
            }
        }

        // Pass 2: compute continuous GPU transforms, 2-focus blur factor, and visual edges
        for (i in 0 until childCount) {
            val child = recyclerView.getChildAt(i) ?: continue
            val holder = recyclerView.getChildViewHolder(child) as? RecentsAdapter.RecentViewHolder

            if (currentMode == RecentsLayoutMode.VERTICALLY || rvW <= 0f) {
                child.translationX = 0f
                child.scaleX = 1f
                child.scaleY = 1f
                child.alpha = 1f
                child.translationZ = 0f
                holder?.updateVisualDepth(
                    scrimAlpha = 0f,
                    rimAlpha = 1f,
                    innerParallaxPx = 0f,
                    depthBlurFactor = 0f,
                    headerAlpha = 1f,
                    badgeAlpha = 1f
                )
                holder?.updateHeaderClipWidth(null)
                continue
            }

            val cardW = child.width.toFloat().coerceAtLeast(1f)
            val layoutStep = (cardW + 4f * density).coerceAtLeast(rvW * 0.48f)
            val childCenter = (child.left + child.right) * 0.5f
            val offset = ((childCenter - focusX) / layoutStep).coerceIn(-4.0f, 2.2f)
            val absOffset = abs(offset)

            if (currentMode == RecentsLayoutMode.STACK) {
                val scale: Float
                val shiftX: Float
                val alpha: Float
                val scrimAlpha: Float
                val rimAlpha: Float
                val zDp: Float
                val headerAlpha: Float
                val badgeAlpha: Float

                val firstPeekPx = (cardW * 0.28f).coerceIn(68f * density, 102f * density)
                val deeperPeekPx = (cardW * 0.14f).coerceIn(30f * density, 48f * density)

                if (offset <= 0f) {
                    val depth = absOffset
                    scale = (1f - depth * 0.065f).coerceIn(0.76f, 1f)
                    val desiredLeftOffset = if (depth <= 1f) {
                        depth * firstPeekPx
                    } else {
                        firstPeekPx + (depth - 1f) * deeperPeekPx
                    }
                    // Compensate for center pivot scaling so left peek edge stays rock-steady
                    val scaleCompensation = cardW * (1f - scale) * 0.5f
                    shiftX = (depth * layoutStep - desiredLeftOffset) - scaleCompensation
                    alpha = (1f - ((depth - 1f).coerceAtLeast(0f)) * 0.16f).coerceIn(0.55f, 1f)
                    // Dynamic depth scrim: active 0.0 -> directly behind 0.14 -> deeper 0.36..0.54
                    scrimAlpha = when {
                        depth <= 1f -> depth * 0.14f
                        else -> (0.14f + (depth - 1f) * 0.22f).coerceIn(0.14f, 0.54f)
                    }
                    rimAlpha = (1f - depth * 0.20f).coerceIn(0.32f, 1f)
                    zDp = (28f - depth * 6f).coerceAtLeast(2f)
                    headerAlpha = (1f - ((depth - 1.15f).coerceAtLeast(0f)) * 0.55f).coerceIn(0.28f, 1f)
                    badgeAlpha = (1f - depth * 3.0f).coerceIn(0f, 1f)
                } else {
                    val lead = offset
                    scale = (1f - lead * 0.03f).coerceIn(0.92f, 1f)
                    shiftX = lead * cardW * 0.18f
                    alpha = (1f - lead * 0.18f).coerceIn(0.66f, 1f)
                    scrimAlpha = (lead * 0.22f).coerceIn(0f, 0.38f)
                    rimAlpha = (1f - lead * 0.14f).coerceIn(0.64f, 1f)
                    zDp = 28f + lead * 4f
                    headerAlpha = (1f - lead * 0.35f).coerceIn(0.55f, 1f)
                    badgeAlpha = (1f - lead * 3.0f).coerceIn(0f, 1f)
                }

                // Exact bidirectional 2-focus blur-to-sharp curve:
                // - Inside [-1.02, 0.08] (active card + card directly behind): CRISP SHARP (blur = 0f)
                // - Outside that pair: smoothstep cubic ramp 0f -> 1f
                var blurFactor = when {
                    offset < -1.02f -> smoothstep(((-1.02f - offset) / 0.78f).coerceIn(0f, 1f))
                    offset > 0.08f -> smoothstep(((offset - 0.08f) / 0.75f).coerceIn(0f, 1f))
                    else -> 0f
                }
                // Soft strict 2-card cap so even during elastic overscroll only 2 cards stay crisp
                if (childCount > 2 && bestDist1 < Float.MAX_VALUE) {
                    val rankOverflow = ((pairDistBuffer[i] - bestDist1) * 2.4f).coerceIn(0f, 0.65f)
                    if (rankOverflow > blurFactor) blurFactor = rankOverflow
                }

                // Subtle inner snapshot parallax (±6px)
                val innerParallaxPx = (-offset * 6f).coerceIn(-6f, 6f)

                child.scaleX = scale
                child.scaleY = scale
                child.translationX = shiftX
                child.alpha = alpha
                val zPx = zDp * density
                child.translationZ = zPx

                visualLeftBuffer[i] = child.left + shiftX + cardW * (1f - scale) * 0.5f
                visualScaleBuffer[i] = scale
                visualZBuffer[i] = zPx

                holder?.updateVisualDepth(
                    scrimAlpha = scrimAlpha,
                    rimAlpha = rimAlpha,
                    innerParallaxPx = innerParallaxPx,
                    depthBlurFactor = blurFactor,
                    headerAlpha = headerAlpha,
                    badgeAlpha = badgeAlpha
                )
            } else if (currentMode == RecentsLayoutMode.SLIDE) {
                // SLIDE: clean overlapping horizontal deck glide without heavy blur cost
                val scale = (1f - absOffset * 0.055f).coerceIn(0.86f, 1f)
                val slideShift = -offset * cardW * 0.10f
                child.scaleX = scale
                child.scaleY = scale
                child.translationX = slideShift
                child.alpha = (1f - absOffset * 0.18f).coerceIn(0.68f, 1f)
                child.translationZ = (14f - absOffset * 3.5f) * density
                val scrimAlpha = (absOffset * 0.16f).coerceIn(0f, 0.34f)
                val rimAlpha = (1f - absOffset * 0.16f).coerceIn(0.45f, 1f)
                val innerParallaxPx = (-offset * 6f).coerceIn(-6f, 6f)
                holder?.updateVisualDepth(
                    scrimAlpha = scrimAlpha,
                    rimAlpha = rimAlpha,
                    innerParallaxPx = innerParallaxPx,
                    depthBlurFactor = 0f,
                    headerAlpha = (1f - absOffset * 0.22f).coerceIn(0.55f, 1f),
                    badgeAlpha = (1f - absOffset * 1.4f).coerceIn(0.2f, 1f)
                )
                holder?.updateHeaderClipWidth(null)
            } else {
                // HORIZONTALLY (Standard): flat crisp side-by-side list with zero blur
                child.scaleX = 1f
                child.scaleY = 1f
                child.translationX = 0f
                child.alpha = (1f - absOffset * 0.10f).coerceIn(0.82f, 1f)
                child.translationZ = 4f * density
                val scrimAlpha = (absOffset * 0.08f).coerceIn(0f, 0.20f)
                holder?.updateVisualDepth(
                    scrimAlpha = scrimAlpha,
                    rimAlpha = 1f,
                    innerParallaxPx = 0f,
                    depthBlurFactor = 0f,
                    headerAlpha = 1f,
                    badgeAlpha = 1f
                )
                holder?.updateHeaderClipWidth(null)
            }
        }

        // Pass 3 (STACK only): dynamically clip each header's right edge at the next overlapping card's left edge
        if (currentMode == RecentsLayoutMode.STACK && rvW > 0f) {
            val headerGapPx = 6f * density
            for (i in 0 until childCount) {
                val child = recyclerView.getChildAt(i) ?: continue
                val holder = recyclerView.getChildViewHolder(child) as? RecentsAdapter.RecentViewHolder ?: continue
                val myLeft = visualLeftBuffer[i]
                val myZ = visualZBuffer[i]
                val myScale = visualScaleBuffer[i].coerceAtLeast(0.1f)
                var nearestOverlayLeft = Float.MAX_VALUE
                for (j in 0 until childCount) {
                    if (i == j) continue
                    if (visualZBuffer[j] > myZ && visualLeftBuffer[j] > myLeft + 4f) {
                        if (visualLeftBuffer[j] < nearestOverlayLeft) {
                            nearestOverlayLeft = visualLeftBuffer[j]
                        }
                    }
                }
                if (nearestOverlayLeft < Float.MAX_VALUE) {
                    val availableScreenW = (nearestOverlayLeft - myLeft - headerGapPx).coerceAtLeast(0f)
                    val availableLocalW = (availableScreenW / myScale).roundToInt()
                    holder.updateHeaderClipWidth(availableLocalW)
                } else {
                    holder.updateHeaderClipWidth(null)
                }
            }
        }

        recyclerView.invalidate()
    }

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

    private fun getFocusAnchorX(rvWidth: Float): Float {
        return if (currentMode == RecentsLayoutMode.STACK) {
            rvWidth * 0.62f
        } else {
            rvWidth * 0.50f
        }
    }

    private fun createVelocitySnapHelper(): PagerSnapHelper {
        return object : PagerSnapHelper() {
            override fun calculateDistanceToFinalSnap(
                layoutManager: RecyclerView.LayoutManager,
                targetView: View
            ): IntArray {
                if (currentMode != RecentsLayoutMode.STACK) {
                    return super.calculateDistanceToFinalSnap(layoutManager, targetView) ?: intArrayOf(0, 0)
                }
                val rvW = recyclerView.width.toFloat()
                if (rvW <= 0f) return intArrayOf(0, 0)
                val focusX = getFocusAnchorX(rvW)
                val childCenter = (targetView.left + targetView.right) * 0.5f
                return intArrayOf((childCenter - focusX).roundToInt(), 0)
            }

            override fun findSnapView(layoutManager: RecyclerView.LayoutManager): View? {
                if (currentMode != RecentsLayoutMode.STACK) {
                    return super.findSnapView(layoutManager)
                }
                val rvW = recyclerView.width.toFloat()
                if (rvW <= 0f) return null
                val focusX = getFocusAnchorX(rvW)
                var closest: View? = null
                var minDiff = Float.MAX_VALUE
                for (i in 0 until layoutManager.childCount) {
                    val child = layoutManager.getChildAt(i) ?: continue
                    val center = (child.left + child.right) * 0.5f
                    val diff = abs(center - focusX)
                    if (diff < minDiff) {
                        minDiff = diff
                        closest = child
                    }
                }
                return closest
            }

            override fun createScroller(layoutManager: RecyclerView.LayoutManager): RecyclerView.SmoothScroller? {
                if (layoutManager !is RecyclerView.SmoothScroller.ScrollVectorProvider) return null
                return createSmoothScroller(context)
            }
        }
    }

    private fun createSmoothScroller(ctx: Context): LinearSmoothScroller {
        return object : LinearSmoothScroller(ctx) {
            override fun calculateSpeedPerPixel(displayMetrics: DisplayMetrics): Float {
                return 80f / displayMetrics.densityDpi
            }

            override fun onTargetFound(targetView: View, state: RecyclerView.State, action: Action) {
                val snapDistance = pagerSnapHelper?.calculateDistanceToFinalSnap(
                    recyclerView.layoutManager ?: return,
                    targetView
                ) ?: return
                val dx = snapDistance[0]
                val dy = snapDistance[1]
                val time = (calculateTimeForDeceleration(maxOf(abs(dx), abs(dy))) * durationScale)
                    .roundToInt()
                    .coerceIn(110, 400)
                action.update(dx, dy, time, springInterpolator)
            }
        }
    }

    private fun attachSwipeToDismiss(swipeDirs: Int) {
        val callback = object : ItemTouchHelper.SimpleCallback(0, swipeDirs) {
            override fun onMove(
                rv: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onItemDismissed(pos)
                    recyclerView.post { applyScrollTransforms() }
                }
            }

            override fun onChildDraw(
                c: Canvas,
                rv: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                val view = viewHolder.itemView
                if (currentMode == RecentsLayoutMode.VERTICALLY) {
                    val fadeDist = view.width.toFloat().coerceAtLeast(1f)
                    val progress = (abs(dX) / fadeDist).coerceIn(0f, 1f)
                    view.alpha = (1f - progress * 0.85f).coerceIn(0.15f, 1f)
                    super.onChildDraw(c, rv, viewHolder, dX, dY, actionState, isCurrentlyActive)
                } else {
                    val fadeDist = (view.height * 0.72f).coerceAtLeast(1f)
                    val progress = (abs(dY) / fadeDist).coerceIn(0f, 1f)
                    view.translationY = dY
                    val dismissScale = 1f - progress * 0.08f
                    view.scaleX = dismissScale
                    view.scaleY = dismissScale
                    view.alpha = (1f - progress * 0.88f).coerceIn(0.12f, 1f)
                }
            }

            override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float {
                return if (currentMode == RecentsLayoutMode.VERTICALLY) 0.42f else 0.28f
            }

            override fun clearView(rv: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(rv, viewHolder)
                viewHolder.itemView.translationY = 0f
                viewHolder.itemView.alpha = 1f
                applyScrollTransforms()
            }
        }
        itemTouchHelper = ItemTouchHelper(callback).also { it.attachToRecyclerView(recyclerView) }
    }

    /**
     * Gentle damped rubber-band pull when overscrolling past the first or last Stack card.
     */
    private inner class RubberBandEdgeEffectFactory : RecyclerView.EdgeEffectFactory() {
        override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect {
            return object : EdgeEffect(view.context) {
                private val sign = if (direction == DIRECTION_LEFT) 1f else -1f

                override fun onPull(deltaDistance: Float) {
                    applyPull(deltaDistance)
                }

                override fun onPull(deltaDistance: Float, displacement: Float) {
                    applyPull(deltaDistance)
                }

                private fun applyPull(deltaDistance: Float) {
                    if (currentMode == RecentsLayoutMode.VERTICALLY) return
                    val maxStretch = view.width * 0.12f
                    val step = deltaDistance * view.width * 0.34f * sign
                    val next = (view.translationX + step).coerceIn(-maxStretch, maxStretch)
                    view.animate().cancel()
                    view.translationX = next
                }

                override fun onRelease() {
                    if (view.translationX != 0f) {
                        view.animate()
                            .translationX(0f)
                            .setDuration(260L)
                            .setInterpolator(springInterpolator)
                            .start()
                    }
                }

                override fun onAbsorb(velocity: Int) {
                    if (currentMode == RecentsLayoutMode.VERTICALLY) return
                    val impulse = (velocity * 0.015f).coerceIn(0f, 36f) * sign
                    view.animate().cancel()
                    view.animate()
                        .translationX(impulse)
                        .setDuration(90L)
                        .setInterpolator(springInterpolator)
                        .withEndAction {
                            view.animate()
                                .translationX(0f)
                                .setDuration(220L)
                                .setInterpolator(springInterpolator)
                                .start()
                        }
                        .start()
                }

                override fun draw(canvas: Canvas?): Boolean = false

                override fun isFinished(): Boolean = true
            }
        }
    }
}
