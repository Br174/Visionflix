package com.streamflixreborn.streamflix.utils

import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.leanback.widget.BaseGridView
import androidx.recyclerview.widget.RecyclerView

/** Small activity-session anchors. No poster bitmap, network result or view is retained after destruction. */
internal class TvPosterFocusMemory : FragmentManager.FragmentLifecycleCallbacks() {
    private data class Part(val recyclerId: Int, val itemId: Long, val position: Int)
    private data class Anchor(val parts: List<Part>, val focusId: Int)
    private class Hook(val key: String, val root: View) {
        var active = false
        var pending: Runnable? = null
        var listener: ViewTreeObserver.OnGlobalFocusChangeListener? = null
    }
    private val anchors = object : LinkedHashMap<String, Anchor>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Anchor>?): Boolean = size > 80
    }
    private val hooks = mutableMapOf<Fragment, Hook>()

    private fun pageKey(fragment: Fragment): String {
        val name = fragment.javaClass.name
        val provider = if (name.endsWith("SearchTvFragment") || name.endsWith("FavoritesTvFragment"))
            "" else UserPreferences.currentProvider?.name.orEmpty()
        val entry = fragment.arguments?.getString("id").orEmpty()
        return "$name|$provider|$entry"
    }

    private fun capture(root: View, focused: View?): Anchor? {
        val focusedView: View = focused ?: return null
        var child: View = focusedView
        val parts = mutableListOf<Part>()
        while (child !== root) {
            val parent = child.parent as? View ?: return null
            if (parent is RecyclerView) {
                val holder = parent.findContainingViewHolder(child) ?: return null
                val position = holder.bindingAdapterPosition
                if (parent.id == View.NO_ID || position == RecyclerView.NO_POSITION) return null
                parts += Part(parent.id, holder.itemId, position)
            }
            child = parent
        }
        if (parts.isEmpty()) return null
        return Anchor(parts.asReversed().toList(), focusedView.id)
    }

    private fun isWithin(root: View, view: View?): Boolean {
        var current = view
        while (current != null) {
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }

    fun hasAnchor(fragment: Fragment): Boolean = hooks[fragment]?.let { anchors.containsKey(it.key) } == true

    fun clear(fragment: Fragment) {
        hooks[fragment]?.let {
            cancel(it)
            anchors.remove(it.key)
        }
    }

    /** If the user navigates on content, that input outranks any delayed restoration. */
    fun cancelPendingForInput(focused: View?) {
        hooks.values.filter { it.active && isWithin(it.root, focused) }.forEach { cancel(it) }
    }

    override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
        if (hooks.containsKey(f)) return
        val hook = Hook(pageKey(f), v)
        hooks[f] = hook
        val listener = ViewTreeObserver.OnGlobalFocusChangeListener { previous, current ->
            if (hook.active && hook.pending == null) {
                val remembered = capture(v, current) ?: capture(v, previous)
                if (remembered != null) anchors[hook.key] = remembered
            }
        }
        hook.listener = listener
        v.viewTreeObserver.addOnGlobalFocusChangeListener(listener)
    }

    fun trackExisting(fm: FragmentManager) {
        fm.fragments.forEach { fragment ->
            fragment.view?.let { view ->
                onFragmentViewCreated(fm, fragment, view, null)
                if (fragment.isResumed) onFragmentResumed(fm, fragment)
            }
        }
    }

    override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
        val hook = hooks[f] ?: return
        hook.active = true
        val anchor = anchors[hook.key] ?: return
        var attempts = 0
        val restore = object : Runnable {
            override fun run() {
                if (!hook.active || !hook.root.isAttachedToWindow || hook.pending !== this) return
                if (restoreAnchor(hook.root, anchor) || ++attempts >= 80) {
                    hook.pending = null
                    return
                }
                hook.root.postDelayed(this, 150)
            }
        }
        hook.pending = restore
        hook.root.post(restore)
    }

    /** Resolve within the selected row before moving to its nested poster. */
    private fun restoreAnchor(root: View, anchor: Anchor): Boolean {
        var container = root
        for (part in anchor.parts) {
            val recycler = container.findViewById<View>(part.recyclerId) as? RecyclerView ?: return false
            val adapter = recycler.adapter ?: return false
            if (adapter.itemCount == 0) return false
            val position = TvPosterPositionPolicy.restoreIndex(part.itemId, part.position,
                adapter.hasStableIds(), adapter.itemCount, adapter::getItemId) ?: return false
            val holder = recycler.findViewHolderForAdapterPosition(position)
            if (recycler is BaseGridView && recycler.selectedPosition != position) {
                recycler.setSelectedPosition(position)
            } else if (holder == null) recycler.scrollToPosition(position)
            container = recycler.findViewHolderForAdapterPosition(position)?.itemView ?: return false
        }
        val wanted = if (anchor.focusId != View.NO_ID) container.findViewById<View>(anchor.focusId) else container
        return (wanted?.takeIf { it.isShown && it.isFocusable } ?: container).requestFocus()
    }

    private fun cancel(hook: Hook) {
        hook.pending?.let { hook.root.removeCallbacks(it) }
        hook.pending = null
    }

    override fun onFragmentPaused(fm: FragmentManager, f: Fragment) {
        hooks[f]?.let { hook ->
            if (hook.pending == null) capture(hook.root, hook.root.findFocus())?.let { anchors[hook.key] = it }
            hook.active = false
            cancel(hook)
        }
    }

    override fun onFragmentViewDestroyed(fm: FragmentManager, f: Fragment) {
        hooks.remove(f)?.let { hook ->
            cancel(hook)
            hook.listener?.let {
                if (hook.root.viewTreeObserver.isAlive) hook.root.viewTreeObserver.removeOnGlobalFocusChangeListener(it)
            }
        }
    }
}
