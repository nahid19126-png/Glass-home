package com.example.ui.popup

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Root container for an individual Floating Popup Window.
 * Detects any ACTION_DOWN inside its bounds (including child WebView, EditText, Buttons, Drag/Resize handles)
 * so the window is immediately brought to the top Z-index without interrupting child event delivery.
 */
class PopupCardFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onWindowActivated: (() -> Unit)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onWindowActivated?.invoke()
        }
        return super.dispatchTouchEvent(ev)
    }
}
