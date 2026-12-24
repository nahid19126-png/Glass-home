package com.example.ui.controlpanel

import android.content.ClipData
import android.graphics.Color
import android.os.Bundle
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.data.LauncherPreferences
import com.example.databinding.ActivityControlPanelTileEditorBinding
import com.example.databinding.ItemTileEditorBinding
import com.example.model.ControlTileConfig
import com.example.model.ControlTileType
import com.example.model.GlassThemeConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

class ControlPanelTileEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityControlPanelTileEditorBinding
    private lateinit var prefs: LauncherPreferences
    private lateinit var activeAdapter: TileEditorGridAdapter
    private lateinit var availableAdapter: TileEditorGridAdapter

    private var allTiles: MutableList<ControlTileConfig> = mutableListOf()
    private var isDraggingTile = false
    private var pendingTileMutation: (() -> Unit)? = null
    private var dragFlushPosted = false
    private val dragFallbackRunnable = Runnable { flushPendingTileDrag() }

    private data class DragPayload(
        val type: ControlTileType,
        val fromActive: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityControlPanelTileEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = LauncherPreferences.getInstance(this)
        allTiles = prefs.controlTiles.value.sortedBy { it.order }.toMutableList()

        setupInsets()
        setupHeader()
        setupListsAndDragDrop()
        applyGlassSurfaces(prefs.glassTheme.value)
        refreshGrids()
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.tileEditorRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.tileEditorRoot.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
    }

    private fun setupHeader() {
        LiquidGlassTouchHelper.attachPressEffect(binding.btnTileEditorBack, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnTileEditorReset, cornerRadiusDp = 99f, pressedScale = 0.94f)

        binding.btnTileEditorBack.setOnClickListener { finish() }
        binding.btnTileEditorReset.setOnClickListener {
            prefs.resetControlTilesToDefaults()
            allTiles = prefs.controlTiles.value.sortedBy { it.order }.toMutableList()
            refreshGrids()
            Toast.makeText(this, R.string.tile_editor_reset_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupListsAndDragDrop() {
        val theme = prefs.glassTheme.value

        activeAdapter = TileEditorGridAdapter(
            isActiveGrid = true,
            themeConfig = theme,
            onTileTapped = { tile ->
                toggleTileEnabled(tile.type, enable = false)
            },
            onTileDragStart = { view, tile ->
                startTileDrag(view, tile.type, fromActive = true)
            },
            onTileDropReorder = { droppedType, targetType ->
                enqueueTileMutationAfterDrag {
                    reorderOrActivateTile(droppedType, targetType)
                }
            },
            onTileDragEnded = {
                scheduleFlushPendingTileDrag()
            }
        )

        availableAdapter = TileEditorGridAdapter(
            isActiveGrid = false,
            themeConfig = theme,
            onTileTapped = { tile ->
                toggleTileEnabled(tile.type, enable = true)
            },
            onTileDragStart = { view, tile ->
                startTileDrag(view, tile.type, fromActive = false)
            },
            onTileDropReorder = { droppedType, _ ->
                enqueueTileMutationAfterDrag {
                    toggleTileEnabled(droppedType, enable = false)
                }
            },
            onTileDragEnded = {
                scheduleFlushPendingTileDrag()
            }
        )

        binding.activeTilesRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.activeTilesRecycler.adapter = activeAdapter

        binding.availableTilesRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.availableTilesRecycler.adapter = availableAdapter

        binding.activeTilesDropZone.setOnDragListener { v, event ->
            handleZoneDrag(v, event, targetIsActiveZone = true)
        }
        binding.availableTilesSheet.setOnDragListener { v, event ->
            handleZoneDrag(v, event, targetIsActiveZone = false)
        }
    }

    private fun applyGlassSurfaces(theme: GlassThemeConfig) {
        val sheetTheme = theme.copy(panelOpacity = theme.panelOpacity.coerceAtLeast(0.22f))
        binding.availableTilesSheet.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = this,
            config = sheetTheme,
            cornerRadiusDp = 28f
        )
    }

    private fun startTileDrag(view: View, type: ControlTileType, fromActive: Boolean) {
        if (isDraggingTile) return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val clip = ClipData.newPlainText("control_tile", type.key)
        val shadow = View.DragShadowBuilder(view)
        isDraggingTile = true
        pendingTileMutation = null
        binding.tileEditorRoot.removeCallbacks(dragFallbackRunnable)
        val started = view.startDragAndDrop(clip, shadow, DragPayload(type, fromActive), 0)
        if (!started) {
            isDraggingTile = false
        }
    }

    private fun handleZoneDrag(zoneView: View, event: DragEvent, targetIsActiveZone: Boolean): Boolean {
        val payload = event.localState as? DragPayload ?: return false
        return when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                isDraggingTile = true
                true
            }
            DragEvent.ACTION_DRAG_ENTERED -> {
                zoneView.animate().scaleX(1.01f).scaleY(1.01f).setDuration(100L).start()
                true
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                zoneView.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                zoneView.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                scheduleFlushPendingTileDrag()
                true
            }
            DragEvent.ACTION_DROP -> {
                zoneView.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                if (payload.fromActive != targetIsActiveZone) {
                    enqueueTileMutationAfterDrag {
                        toggleTileEnabled(payload.type, enable = targetIsActiveZone)
                    }
                }
                true
            }
            else -> false
        }
    }

    private fun enqueueTileMutationAfterDrag(action: () -> Unit) {
        if (!isDraggingTile) {
            action()
            return
        }
        pendingTileMutation = action
        binding.tileEditorRoot.removeCallbacks(dragFallbackRunnable)
        binding.tileEditorRoot.postDelayed(dragFallbackRunnable, 120L)
    }

    private fun scheduleFlushPendingTileDrag() {
        binding.tileEditorRoot.removeCallbacks(dragFallbackRunnable)
        if (!dragFlushPosted) {
            dragFlushPosted = true
            binding.tileEditorRoot.post { flushPendingTileDrag() }
        }
    }

    private fun flushPendingTileDrag() {
        binding.tileEditorRoot.removeCallbacks(dragFallbackRunnable)
        dragFlushPosted = false
        isDraggingTile = false
        val mutation = pendingTileMutation
        pendingTileMutation = null
        mutation?.invoke()
    }

    private fun toggleTileEnabled(type: ControlTileType, enable: Boolean) {
        val activeCount = allTiles.count { it.enabled }
        if (!enable && activeCount <= 1) {
            return
        }
        val targetIndex = allTiles.indexOfFirst { it.type == type }
        if (targetIndex < 0) return
        val item = allTiles.removeAt(targetIndex).copy(enabled = enable)
        if (enable) {
            val insertAt = allTiles.indexOfLast { it.enabled }.let { if (it < 0) 0 else it + 1 }
            allTiles.add(insertAt, item)
        } else {
            allTiles.add(item)
        }
        persistAndRefresh()
    }

    private fun reorderOrActivateTile(droppedType: ControlTileType, targetType: ControlTileType) {
        if (droppedType == targetType) return
        val fromIdx = allTiles.indexOfFirst { it.type == droppedType }
        val toIdx = allTiles.indexOfFirst { it.type == targetType }
        if (fromIdx < 0 || toIdx < 0) return

        val moved = allTiles.removeAt(fromIdx).copy(enabled = true)
        val boundedTo = toIdx.coerceIn(0, allTiles.size)
        allTiles.add(boundedTo, moved)
        persistAndRefresh()
    }

    private fun persistAndRefresh() {
        val normalized = allTiles.mapIndexed { idx, cfg -> cfg.copy(order = idx) }
        allTiles = normalized.toMutableList()
        prefs.updateControlTiles(normalized)
        refreshGrids()
    }

    private fun refreshGrids() {
        val active = allTiles.filter { it.enabled }.sortedBy { it.order }
        val available = allTiles.filter { !it.enabled }.sortedBy { it.order }
        activeAdapter.submitList(active)
        availableAdapter.submitList(available)
    }

    private class TileEditorGridAdapter(
        private val isActiveGrid: Boolean,
        private val themeConfig: GlassThemeConfig,
        private val onTileTapped: (ControlTileConfig) -> Unit,
        private val onTileDragStart: (View, ControlTileConfig) -> Unit,
        private val onTileDropReorder: (ControlTileType, ControlTileType) -> Unit,
        private val onTileDragEnded: () -> Unit
    ) : RecyclerView.Adapter<TileEditorGridAdapter.Holder>() {

        private val items = mutableListOf<ControlTileConfig>()

        fun submitList(newItems: List<ControlTileConfig>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemTileEditorBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class Holder(private val binding: ItemTileEditorBinding) :
            RecyclerView.ViewHolder(binding.root) {

            init {
                LiquidGlassTouchHelper.attachPressEffect(
                    binding.tileEditorCard,
                    cornerRadiusDp = 99f,
                    pressedScale = 0.95f
                )
            }

            fun bind(tile: ControlTileConfig) {
                val ctx = binding.root.context
                binding.tileEditorIcon.setImageResource(tile.type.iconRes)
                binding.tileEditorLabel.setText(tile.type.labelRes)

                if (isActiveGrid) {
                    binding.tileEditorCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                        context = ctx,
                        config = themeConfig,
                        cornerRadiusDp = 99f,
                        isActive = true,
                        activeAccentColor = 0xFFE8F1FF.toInt()
                    )
                    binding.tileEditorLabel.setTextColor(0xFF0F172A.toInt())
                    binding.tileEditorIcon.setColorFilter(0xFF1D4ED8.toInt())
                } else {
                    binding.tileEditorCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
                        context = ctx,
                        config = themeConfig.copy(panelOpacity = 0.16f),
                        cornerRadiusDp = 99f,
                        isActive = false
                    )
                    binding.tileEditorLabel.setTextColor(Color.WHITE)
                    binding.tileEditorIcon.setColorFilter(0xFFE2E8F0.toInt())
                }

                binding.tileEditorCard.setOnClickListener {
                    onTileTapped(tile)
                }

                binding.tileEditorCard.setOnLongClickListener { v ->
                    onTileDragStart(v, tile)
                    true
                }

                binding.tileEditorCard.setOnDragListener { v, event ->
                    val payload = event.localState as? DragPayload ?: return@setOnDragListener false
                    when (event.action) {
                        DragEvent.ACTION_DRAG_STARTED -> true
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(90L).start()
                            true
                        }
                        DragEvent.ACTION_DRAG_EXITED -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                            true
                        }
                        DragEvent.ACTION_DRAG_ENDED -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                            onTileDragEnded()
                            true
                        }
                        DragEvent.ACTION_DROP -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                            onTileDropReorder(payload.type, tile.type)
                            true
                        }
                        else -> false
                    }
                }
            }
        }
    }
}
