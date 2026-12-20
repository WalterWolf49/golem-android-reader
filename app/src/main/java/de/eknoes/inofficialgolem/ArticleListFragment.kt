package de.eknoes.inofficialgolem

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.os.AsyncTask
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageButton
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.withClip
import androidx.core.view.MenuItemCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.android.volley.toolbox.ImageLoader
import com.android.volley.toolbox.NetworkImageView
import com.android.volley.toolbox.Volley
import com.google.android.material.snackbar.Snackbar
import de.eknoes.inofficialgolem.updater.GolemFetcher
import de.eknoes.inofficialgolem.utils.NetworkUtils
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

/**
 * The article list. Swiping an item right toggles its star, swiping it left toggles read;
 * each swipe shows a snackbar with Undo. The same actions are offered to accessibility services.
 */
class ArticleListFragment : Fragment(R.layout.fragment_articlelist) {

    private var fetcher: GolemFetcher? = null
    private var adapter: ArticleAdapter? = null
    private var swipeLayout: SwipeRefreshLayout? = null
    private var emptyText: TextView? = null
    private var list: RecyclerView? = null

    /** Where to scroll once the next load has finished; see [restorePosition]. */
    private var pendingPosition: ListPosition? = null
    private var listener: OnArticleSelectedListener? = null
    private val reloadList = Runnable { reload() }

    /** Reloads once a recently read article's time is up, so the filter hides it. */
    private val expireRead = Runnable { reload() }

    private val repository: ArticleRepository
        get() = ArticleRepository.get(requireContext())

    interface OnArticleSelectedListener {
        fun onArticleSelected(articleUrl: String, forceWebview: Boolean)

        fun onArticleSelected(articleUrl: String)
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        listener = context as? OnArticleSelectedListener
            ?: throw ClassCastException("$context must implement OnArticleSelectedListener")
    }

    override fun onDetach() {
        super.onDetach()
        listener = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        swipeLayout = view.findViewById(R.id.swipeRefresh)
        emptyText = view.findViewById(R.id.emptyText)

        val articleAdapter = ArticleAdapter(requireContext())
        // The articles load in the background. Restoring the scroll position (after Android
        // recreated the app) must wait for them, or it is applied to an empty list and lost.
        articleAdapter.stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
        adapter = articleAdapter
        val list = view.findViewById<RecyclerView>(R.id.articleList)
        this.list = list
        list.adapter = articleAdapter
        list.addItemDecoration(DividerItemDecoration(list.context, DividerItemDecoration.VERTICAL))
        ItemTouchHelper(SwipeCallback(requireContext())).attachToRecyclerView(list)

        swipeLayout?.setOnRefreshListener { refresh(true) }

        pendingPosition = savedInstanceState?.getIntArray(STATE_POSITION)?.let(ListPosition::fromArray)
            ?: lastPosition
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (capturePosition() ?: lastPosition)?.let { outState.putIntArray(STATE_POSITION, it.toArray()) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        adapter = null
        list = null
        swipeLayout = null
        emptyText = null
    }

    override fun onStart() {
        super.onStart()
        repository.addListener(reloadList)
        if (pendingPosition == null) pendingPosition = lastPosition
        reload()
    }

    override fun onStop() {
        super.onStop()
        repository.removeListener(reloadList)
        list?.removeCallbacks(expireRead)
        capturePosition()?.let { lastPosition = it }
    }

    /** The article at the top of the list and how far it is scrolled, or null if nothing is shown. */
    private fun capturePosition(): ListPosition? {
        val list = list ?: return null
        val layoutManager = list.layoutManager as? LinearLayoutManager ?: return null
        val index = layoutManager.findFirstVisibleItemPosition()
        val article = adapter?.currentList?.getOrNull(index) ?: return null
        val offset = (layoutManager.findViewByPosition(index)?.top ?: 0) - list.paddingTop
        return ListPosition(article.id, index, offset)
    }

    /**
     * Scrolls back to the article that was at the top when the list was left, wherever it is in
     * the reloaded list. Whatever reset the list meanwhile (a new screen, Android restoring the
     * app, a refresh), the reader is back where they were. If that article is gone, for example
     * hidden by a filter, the list goes to the same index instead.
     */
    private fun restorePosition() {
        val position = pendingPosition ?: return
        val items = adapter?.currentList ?: return
        val layoutManager = list?.layoutManager as? LinearLayoutManager ?: return
        if (items.isEmpty()) return
        pendingPosition = null
        val index = items.indexOfFirst { it.id == position.articleId }
            .takeIf { it >= 0 } ?: position.index.coerceAtMost(items.size - 1)
        layoutManager.scrollToPositionWithOffset(index, position.offset)
    }

    override fun onResume() {
        super.onResume()
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
        val lastRefresh = prefs.getLong("last_refresh", 0)
        val refreshLimit = prefs.getInt("refresh_limit", 5) // minutes
        val now = System.currentTimeMillis()

        if (refreshLimit != 0 && lastRefresh + refreshLimit.toLong() * 60 * 1000 < now) {
            Log.d(TAG, "onResume: Refresh, last refresh was ${(now - lastRefresh) / 1000}sec ago")
            refresh(false)
        } else {
            Log.d(TAG, "onResume: No refresh, last refresh was ${(now - lastRefresh) / 1000}sec ago")
        }
    }

    fun refresh(force: Boolean) {
        val context = requireContext()
        if (!force && PreferenceManager.getDefaultSharedPreferences(context).getBoolean("only_wifi", false)
            && !NetworkUtils.hasWifiConnection(context)) {
            return
        }
        if (fetcher?.status == AsyncTask.Status.RUNNING) return

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()) {
            swipeLayout?.isRefreshing = true
        }
        val appContext = context.applicationContext
        @Suppress("DEPRECATION")
        fetcher = GolemFetcher(context) {
            ArticleRepository.get(appContext).articlesUpdated()
            swipeLayout?.isRefreshing = false
            null
        }.also { it.execute() }
    }

    /** Loads the articles that pass the current filters in the background and shows them. */
    private fun reload() {
        val context = context ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val limit = ArticleLimit.fromPreferences(prefs)
        val filter = ArticleFilter.fromPreferences(prefs)
        val excludeFilter = ExcludeFilter.fromPreferences(prefs)
        val repository = ArticleRepository.get(context)
        val oldestFirst = prefs.getBoolean(PREF_OLDEST_FIRST, false)
        val keep = if (filter.hideRead) keptRead.keep(SystemClock.elapsedRealtime()) else emptySet()
        repository.runAsync({ repository.loadArticles(limit, filter, excludeFilter, keep, oldestFirst) }) { loaded ->
            val articleAdapter = adapter ?: return@runAsync
            articleAdapter.submitList(loaded) { restorePosition() }
            showEmptyText(loaded.isEmpty(), filter.isActive)
            if (filter.hideRead && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                keptRead.shown(loaded, SystemClock.elapsedRealtime())
            }
            scheduleReadExpiry()
        }
    }

    /** Reloads when the first article kept by [keptRead] has had its time, so it goes. */
    private fun scheduleReadExpiry() {
        val list = list ?: return
        list.removeCallbacks(expireRead)
        val expiry = keptRead.firstExpiry() ?: return
        val delay = expiry - SystemClock.elapsedRealtime()
        list.postDelayed(expireRead, delay.coerceAtLeast(0) + EXPIRY_SLACK_MILLIS)
    }

    /** Shows a hint when the list is empty: either nothing is fetched yet or the filter hides everything. */
    private fun showEmptyText(empty: Boolean, filtered: Boolean) {
        val text = emptyText ?: return
        text.visibility = if (empty) View.VISIBLE else View.GONE
        text.setText(if (filtered) R.string.empty_filtered else R.string.empty_list)
    }

    // region Menu

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        @Suppress("DEPRECATION")
        super.onCreateOptionsMenu(menu, inflater)
        inflater.inflate(R.menu.menu_articlelist, menu)
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        @Suppress("DEPRECATION")
        super.onPrepareOptionsMenu(menu)
        val filter = currentFilter()
        menu.findItem(R.id.filter_hide_read)?.isChecked = filter.hideRead
        val starredId = when (filter.starred) {
            ArticleFilter.Starred.ONLY -> R.id.filter_starred_only
            ArticleFilter.Starred.HIDE -> R.id.filter_starred_hide
            ArticleFilter.Starred.ALL -> R.id.filter_starred_all
        }
        menu.findItem(starredId)?.isChecked = true
        val oldestFirst = PreferenceManager.getDefaultSharedPreferences(requireContext())
            .getBoolean(PREF_OLDEST_FIRST, false)
        menu.findItem(if (oldestFirst) R.id.sort_oldest_first else R.id.sort_newest_first)?.isChecked = true
        menu.findItem(R.id.action_filter)?.let { item ->
            // Highlight the filter icon while it hides articles.
            val color = if (filter.isActive) ContextCompat.getColor(requireContext(), R.color.colorAccent) else Color.WHITE
            MenuItemCompat.setIconTintList(item, ColorStateList.valueOf(color))
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val filter = currentFilter()
        when (item.itemId) {
            R.id.action_mark_all_read -> markAllRead()
            R.id.filter_hide_read -> applyFilter(filter.withHideRead(!filter.hideRead))
            R.id.filter_starred_all -> applyFilter(filter.withStarred(ArticleFilter.Starred.ALL))
            R.id.filter_starred_only -> applyFilter(filter.withStarred(ArticleFilter.Starred.ONLY))
            R.id.filter_starred_hide -> applyFilter(filter.withStarred(ArticleFilter.Starred.HIDE))
            R.id.sort_newest_first -> applySortOrder(false)
            R.id.sort_oldest_first -> applySortOrder(true)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun currentFilter() =
        ArticleFilter.fromPreferences(PreferenceManager.getDefaultSharedPreferences(requireContext()))

    private fun applyFilter(filter: ArticleFilter) {
        // Switching the filter hides read articles at once, not after a while.
        keptRead.clear()
        filter.save(PreferenceManager.getDefaultSharedPreferences(requireContext()))
        requireActivity().invalidateOptionsMenu()
        reload()
    }

    private fun applySortOrder(oldestFirst: Boolean) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
        if (prefs.getBoolean(PREF_OLDEST_FIRST, false) == oldestFirst) return
        prefs.edit { putBoolean(PREF_OLDEST_FIRST, oldestFirst) }
        requireActivity().invalidateOptionsMenu()
        // Start at the top of the new order rather than at the old scroll position.
        pendingPosition = ListPosition(-1, 0, 0)
        reload()
    }

    private fun markAllRead() {
        val repository = repository
        repository.runAsync({ repository.markAllRead() }) { urls ->
            val view = view ?: return@runAsync
            if (urls.isEmpty()) {
                Snackbar.make(view, R.string.nothing_unread, Snackbar.LENGTH_SHORT).show()
                return@runAsync
            }
            Snackbar.make(view, resources.getQuantityString(R.plurals.marked_all_read, urls.size, urls.size), Snackbar.LENGTH_LONG)
                .setAction(R.string.undo) { repository.runAsync { repository.setRead(urls, false) } }
                .show()
        }
    }

    // endregion

    // region Read and starred actions

    private fun toggleStarred(article: Article) {
        val url = article.url ?: return
        setStarred(url, !article.isStarred, withUndo = true)
    }

    private fun toggleRead(article: Article) {
        val url = article.url ?: return
        setRead(url, !article.isRead, withUndo = true)
    }

    private fun setStarred(url: String, starred: Boolean, withUndo: Boolean) {
        val repository = repository
        repository.runAsync { repository.setStarred(url, starred) }
        if (withUndo) {
            showUndo(if (starred) R.string.starred else R.string.unstarred) {
                setStarred(url, !starred, withUndo = false)
            }
        }
    }

    private fun setRead(url: String, read: Boolean, withUndo: Boolean) {
        val repository = repository
        repository.runAsync { repository.setRead(url, read) }
        if (withUndo) {
            showUndo(if (read) R.string.marked_read else R.string.marked_unread) {
                setRead(url, !read, withUndo = false)
            }
        }
    }

    private fun showUndo(message: Int, undo: () -> Unit) {
        val view = view ?: return
        Snackbar.make(view, message, Snackbar.LENGTH_LONG)
            .setAction(R.string.undo) { undo() }
            .show()
    }

    // endregion

    /**
     * Swipe actions. The swipe never completes in ItemTouchHelper's sense: an item that
     * ItemTouchHelper considers swiped stays drawn off-screen until it leaves the list, and
     * these items stay. Instead the item always slides back when released, and the action
     * runs once it is back if it was dragged past [ACTION_FRACTION] of its width.
     */
    private inner class SwipeCallback(context: Context) :
        ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

        private val starColor = ContextCompat.getColor(context, R.color.colorAccent)
        private val readColor = ContextCompat.getColor(context, R.color.swipeRead)
        private val paint = Paint()
        private val iconMargin = (24 * context.resources.displayMetrics.density).toInt()

        /** The item dragged far enough to act on release, and in which direction (true = right). */
        private var armed: RecyclerView.ViewHolder? = null
        private var armedRight = false

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ) = false

        // Never let ItemTouchHelper finish a swipe, neither by distance nor by a fling.
        override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder) = Float.MAX_VALUE

        override fun getSwipeEscapeVelocity(defaultValue: Float) = Float.MAX_VALUE

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        /** Slows the slide back a little (the default borrows the list's 120 ms remove animation). */
        override fun getAnimationDuration(
            recyclerView: RecyclerView, animationType: Int, animateDx: Float, animateDy: Float,
        ): Long = if (animationType == ItemTouchHelper.ANIMATION_TYPE_SWIPE_CANCEL) SLIDE_BACK_MILLIS
        else super.getAnimationDuration(recyclerView, animationType, animateDx, animateDy)

        /** Called once the released item has slid back: act if it was dragged far enough. */
        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            if (armed !== viewHolder) return
            armed = null
            val position = viewHolder.bindingAdapterPosition
            val article = adapter?.currentList?.getOrNull(position) ?: return
            if (armedRight) toggleStarred(article) else toggleRead(article)
        }

        override fun onChildDraw(
            c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
            dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean,
        ) {
            val position = viewHolder.bindingAdapterPosition
            val articleAdapter = adapter
            if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE
                && articleAdapter != null && position != RecyclerView.NO_POSITION) {
                val article = articleAdapter.currentList[position]
                val item = viewHolder.itemView
                val right = dX > 0

                if (isCurrentlyActive) {
                    val pastThreshold = abs(dX) >= item.width * ACTION_FRACTION
                    if (pastThreshold && (armed !== viewHolder || armedRight != right)) {
                        item.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        armed = viewHolder
                        armedRight = right
                    } else if (!pastThreshold && armed === viewHolder) {
                        armed = null
                    }
                }

                if (dX != 0f) {
                    drawBackground(c, recyclerView, item, article, dX, right,
                        isCurrentlyActive && armed === viewHolder)
                }
            }
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }

        private fun drawBackground(
            c: Canvas, recyclerView: RecyclerView, item: View, article: Article,
            dX: Float, right: Boolean, armedNow: Boolean,
        ) {
            paint.color = if (right) starColor else readColor
            // Faint until the drag is far enough to act, so it is clear when letting go will do something.
            paint.alpha = if (armedNow) 255 else 110
            val left = if (right) item.left.toFloat() else item.right + dX
            val end = if (right) item.left + dX else item.right.toFloat()
            c.drawRect(left, item.top.toFloat(), end, item.bottom.toFloat(), paint)

            @DrawableRes val iconRes = when {
                right && article.isStarred -> R.drawable.ic_star_border
                right -> R.drawable.ic_star
                article.isRead -> R.drawable.ic_mark_unread
                else -> R.drawable.ic_done
            }
            ContextCompat.getDrawable(recyclerView.context, iconRes)?.mutate()?.let { icon ->
                icon.setTint(Color.WHITE)
                val top = item.top + (item.height - icon.intrinsicHeight) / 2
                val iconLeft = if (right) item.left + iconMargin
                else item.right - iconMargin - icon.intrinsicWidth
                icon.setBounds(iconLeft, top, iconLeft + icon.intrinsicWidth, top + icon.intrinsicHeight)
                c.withClip(left, item.top.toFloat(), end, item.bottom.toFloat()) { icon.draw(c) }
            }
        }
    }

    private inner class ArticleAdapter(context: Context) : ListAdapter<Article, ArticleViewHolder>(DIFF) {

        private val imageLoader = ImageLoader(
            Volley.newRequestQueue(context.applicationContext),
            object : ImageLoader.ImageCache {
                private val cache = LruCache<String, Bitmap>(20)
                override fun getBitmap(url: String): Bitmap? = cache.get(url)
                override fun putBitmap(url: String, bitmap: Bitmap) {
                    cache.put(url, bitmap)
                }
            })

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = getItem(position).id.toLong()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ArticleViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.list_article, parent, false)
        )

        override fun onBindViewHolder(holder: ArticleViewHolder, position: Int) {
            holder.bind(getItem(position), imageLoader)
        }
    }

    private inner class ArticleViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.articleTitle)
        private val subheading: TextView = view.findViewById(R.id.articleSubtitle)
        private val teaser: TextView = view.findViewById(R.id.articleTeaser)
        private val info: TextView = view.findViewById(R.id.articleInfo)
        private val image: NetworkImageView = view.findViewById(R.id.articleImage)
        private val star: ImageButton = view.findViewById(R.id.articleStar)
        private val accessibilityActions = mutableListOf<Int>()

        init {
            // Rounded corners: clip the image to a rounded outline.
            val radius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, view.resources.displayMetrics)
            image.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, radius)
                }
            }
            image.clipToOutline = true
        }

        fun bind(article: Article, imageLoader: ImageLoader) {
            val context = itemView.context
            title.text = article.title
            subheading.text = article.subheadline
            teaser.text = article.teaser
            info.text = context.getString(R.string.article_published,
                SimpleDateFormat(
                    if (DateFormat.is24HourFormat(context)) "dd.MM.yyyy HH:mm" else "dd.MM.yyyy h:mm a",
                    Locale.getDefault()
                ).format(article.getDate()))
            image.setImageUrl(article.imgUrl, imageLoader)

            // Read articles are dimmed; views are recycled, so always set the alpha.
            val alpha = if (article.isRead) READ_ALPHA else 1f
            listOf(title, subheading, teaser, info, image).forEach { it.alpha = alpha }

            val starred = article.isStarred
            star.setImageResource(if (starred) R.drawable.ic_star else R.drawable.ic_star_border)
            ImageViewCompat.setImageTintList(star,
                if (starred) ColorStateList.valueOf(ContextCompat.getColor(context, R.color.colorAccent))
                else themeColor(context, android.R.attr.textColorSecondary))
            val starLabel = context.getString(if (starred) R.string.action_unstar else R.string.action_star)
            star.contentDescription = starLabel
            star.setOnClickListener { setStarred(article.url ?: return@setOnClickListener, !starred, withUndo = false) }

            val url = article.url
            itemView.setOnClickListener { url?.let { listener?.onArticleSelected(it, false) } }
            itemView.setOnLongClickListener {
                url?.let { listener?.onArticleSelected(it, true) }
                true
            }

            // Offer the swipe actions to accessibility services too.
            accessibilityActions.forEach { ViewCompat.removeAccessibilityAction(itemView, it) }
            accessibilityActions.clear()
            val readLabel = context.getString(if (article.isRead) R.string.action_mark_unread else R.string.action_mark_read)
            accessibilityActions += ViewCompat.addAccessibilityAction(itemView, starLabel) { _, _ ->
                toggleStarred(article)
                true
            }
            accessibilityActions += ViewCompat.addAccessibilityAction(itemView, readLabel) { _, _ ->
                toggleRead(article)
                true
            }
        }

        private fun themeColor(context: Context, attr: Int): ColorStateList {
            val value = TypedValue()
            context.theme.resolveAttribute(attr, value, true)
            return if (value.resourceId != 0) ContextCompat.getColorStateList(context, value.resourceId)!!
            else ColorStateList.valueOf(value.data)
        }
    }

    /**
     * Which read articles the list keeps showing while read articles are hidden. An article
     * the list showed unread and finds read on a later load (marked read in the list, or opened
     * and read meanwhile) stays for [KEEP_READ_MILLIS] from that load, that is from when the
     * reader is back at the list, then goes. Times are [SystemClock.elapsedRealtime].
     */
    @VisibleForTesting
    internal class KeptRead {
        /** Articles last shown unread: they may be read by the next load. */
        private var shownUnread = emptySet<Int>()

        /** Read articles still shown, with the time each goes. */
        private val expiries = mutableMapOf<Int, Long>()

        /** The ids the next load at [now] should keep, even when read. */
        @Synchronized
        fun keep(now: Long): Set<Int> {
            expiries.values.removeAll { it <= now }
            return shownUnread + expiries.keys
        }

        /** Records the list as loaded and shown at [now]. */
        @Synchronized
        fun shown(articles: List<Article>, now: Long) {
            for (article in articles) {
                if (article.isRead && article.id in shownUnread) expiries[article.id] = now + KEEP_READ_MILLIS
                if (!article.isRead) expiries.remove(article.id)
            }
            shownUnread = articles.filter { !it.isRead }.map { it.id }.toSet()
        }

        @Synchronized
        fun firstExpiry(): Long? = expiries.values.minOrNull()

        @Synchronized
        fun clear() {
            shownUnread = emptySet()
            expiries.clear()
        }
    }

    private data class ListPosition(val articleId: Int, val index: Int, val offset: Int) {
        fun toArray() = intArrayOf(articleId, index, offset)

        companion object {
            fun fromArray(values: IntArray) =
                if (values.size == 3) ListPosition(values[0], values[1], values[2]) else null
        }
    }

    internal companion object {
        private const val STATE_POSITION = "list_position"
        const val PREF_OLDEST_FIRST = "sort_oldest_first"

        /**
         * The position when a list was last left, kept for as long as the app's process lives:
         * a new list screen (for example after Up) continues there, a fresh app start does not.
         */
        private var lastPosition: ListPosition? = null

        /** Read articles still shown while read articles are hidden; kept as long as the process. */
        private val keptRead = KeptRead()

        /** How long a read article stays in the list, counted from when the list shows it read. */
        const val KEEP_READ_MILLIS = 10 * 60 * 1000L

        /** Forgets the remembered list position and kept articles, so each test starts afresh. */
        @VisibleForTesting
        fun forgetPositionForTests() {
            lastPosition = null
            keptRead.clear()
        }

        private const val TAG = "ArticleListFragment"
        private const val READ_ALPHA = 0.5f

        /** Waits a little past the expiry, so the reload surely finds the article's time up. */
        private const val EXPIRY_SLACK_MILLIS = 500L

        /** How far, as a fraction of the item's width, a swipe must go to act on release. */
        private const val ACTION_FRACTION = 0.3f

        /** How long a released item takes to slide back into place. */
        private const val SLIDE_BACK_MILLIS = 300L

        private val DIFF = object : DiffUtil.ItemCallback<Article>() {
            override fun areItemsTheSame(oldItem: Article, newItem: Article) = oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: Article, newItem: Article) =
                oldItem.url == newItem.url &&
                        oldItem.title == newItem.title &&
                        oldItem.subheadline == newItem.subheadline &&
                        oldItem.teaser == newItem.teaser &&
                        oldItem.getDate() == newItem.getDate() &&
                        oldItem.imgUrl == newItem.imgUrl &&
                        oldItem.isRead == newItem.isRead &&
                        oldItem.isStarred == newItem.isStarred
        }
    }
}
