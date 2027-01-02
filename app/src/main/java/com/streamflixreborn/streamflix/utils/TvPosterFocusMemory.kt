package com.streamflixreborn.streamflix.utils

import android.os.Bundle
import android.view.ViewGroup
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.adapters.AppAdapter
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
    private class Hook(val key: Fragment, val root: View) {
        var active = false
        var pending: Runnable? = null
        var listener: ViewTreeObserver.OnGlobalFocusChangeListener? = null
    }
    // FragmentManager keeps each visit alive for exactly its back-stack lifetime.
    private val anchors = VisitMemory<Fragment, Anchor>()
    private val hooks = mutableMapOf<Fragment, Hook>()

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
        if (parts.isEmpty() && (focusedView === root || focusedView.id == View.NO_ID)) return null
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
        val hook = Hook(f, v)
        hooks[f] = hook
        val listener = ViewTreeObserver.OnGlobalFocusChangeListener { previous, current ->
            if (hook.active && hook.pending == null) {
                val remembered = capture(v, current) ?: if (isWithin(v, current)) null else capture(v, previous)
                if (current != null && isWithin(v, current) && remembered == null) anchors.remove(f)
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
        cancel(hook)
        val anchor = anchors[hook.key]
        if (anchor == null && f is com.streamflixreborn.streamflix.fragments.search.SearchTvFragment) return
        var attempts = 0
        val restore = object : Runnable {
            override fun run() {
                if (!hook.active || !hook.root.isAttachedToWindow || hook.pending !== this) return
                val done = if (anchor == null) initial(hook.root, attempts)
                    else restoreAnchor(hook.root, anchor, attempts >= 20)
                if (done || ++attempts >= 80) {
                    if (done) capture(hook.root, hook.root.findFocus())?.let { anchors[f] = it }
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
    private fun initial(root: View, attempt: Int): Boolean {
        for (id in intArrayOf(R.id.btn_swiper_watch_now, R.id.btn_movie_watch_now, R.id.btn_tv_show_watch_now)) {
            val watch = root.findViewById<View>(id)
            if (watch != null && watch.isShown && watch.isEnabled && watch.requestFocus()) return true
        }
        val artist = root.findViewById<RecyclerView>(R.id.vgv_people_filmography)
        if (artist != null) {
            if (artist.tag == "returning-to-featured") return true
            val first = artist.findViewHolderForAdapterPosition(0)?.itemView ?: return false
            return first.isShown && first.requestFocus()
        }
        return firstPoster(root, attempt)
    }

    private fun firstPoster(view: View, attempt: Int): Boolean {
        if (view !is ViewGroup || !view.isShown) return false
        val adapter = (view as? RecyclerView)?.adapter as? AppAdapter
        if (adapter != null && view is RecyclerView) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                val pos = view.getChildAdapterPosition(child)
                if (pos !in 0 until adapter.itemCount) continue
                val type = AppAdapter.Type.entries.getOrNull(adapter.getItemViewType(pos))?.name.orEmpty()
                if (type.contains("SWIPER") && attempt < 8) return false
                if (type.startsWith("MOVIE_") || type.startsWith("TV_SHOW_") ||
                    type.startsWith("EPISODE_") || type.startsWith("PEOPLE_") ||
                    type.startsWith("GENRE_") || type.startsWith("SEASON_")) {
                    if (child.isShown && child.requestFocus()) return true
                }
                if (firstPoster(child, attempt)) return true
            }
            return false
        }
        for (i in 0 until view.childCount) if (firstPoster(view.getChildAt(i), attempt)) return true
        return false
    }

    private fun restoreAnchor(root: View, anchor: Anchor, fallback: Boolean): Boolean {
        var container = root
        for (part in anchor.parts) {
            val recycler = container.findViewById<View>(part.recyclerId) as? RecyclerView ?: return false
            val adapter = recycler.adapter ?: return false
            if (adapter.itemCount == 0) return false
            val position = TvPosterPositionPolicy.restoreIndex(part.itemId, part.position,
                adapter.hasStableIds(), adapter.itemCount, adapter::getItemId) ?: if (fallback) part.position.coerceIn(0, adapter.itemCount - 1) else return false
            val holder = recycler.findViewHolderForAdapterPosition(position)
            if (recycler is BaseGridView && recycler.selectedPosition != position) {
                recycler.setSelectedPosition(position)
            } else if (holder == null) recycler.scrollToPosition(position)
            container = recycler.findViewHolderForAdapterPosition(position)?.itemView ?: return false
        }
        val wanted = if (anchor.focusId != View.NO_ID) container.findViewById<View>(anchor.focusId) else container
        if (anchor.parts.isEmpty() && wanted == null) return false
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
