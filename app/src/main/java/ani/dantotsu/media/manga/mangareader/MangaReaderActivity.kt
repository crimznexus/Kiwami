package ani.dantotsu.media.manga.mangareader

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_PAGE_DOWN
import android.view.KeyEvent.KEYCODE_PAGE_UP
import android.view.KeyEvent.KEYCODE_VOLUME_DOWN
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.AdapterView
import android.widget.CheckBox
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.math.MathUtils.clamp
import androidx.core.view.GestureDetectorCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import ani.dantotsu.GesturesListener
import ani.dantotsu.NoPaddingArrayAdapter
import ani.dantotsu.R
import ani.dantotsu.connections.anilist.Anilist
import ani.dantotsu.connections.crashlytics.CrashlyticsInterface
import ani.dantotsu.connections.updateProgress
import ani.dantotsu.currContext
import ani.dantotsu.databinding.ActivityMangaReaderBinding
import ani.dantotsu.dp
import ani.dantotsu.hideSystemBarsExtendView
import ani.dantotsu.isOnline
import ani.dantotsu.logError
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaDetailsViewModel
import ani.dantotsu.media.MediaNameAdapter
import ani.dantotsu.media.MediaSingleton
import ani.dantotsu.media.manga.MangaCache
import ani.dantotsu.media.manga.MangaChapter
import ani.dantotsu.others.ImageViewDialog
import ani.dantotsu.download.findValidName
import ani.dantotsu.download.DownloadsManager
import ani.dantotsu.download.manga.MangaAutoDownloader
import ani.dantotsu.parsers.DynamicMangaParser
import ani.dantotsu.parsers.HMangaSources
import ani.dantotsu.parsers.MangaImage
import ani.dantotsu.parsers.MangaSources
import ani.dantotsu.px
import ani.dantotsu.setSafeOnClickListener
import ani.dantotsu.settings.CurrentReaderSettings
import ani.dantotsu.settings.CurrentReaderSettings.Companion.applyWebtoon
import ani.dantotsu.settings.CurrentReaderSettings.Directions.BOTTOM_TO_TOP
import ani.dantotsu.settings.CurrentReaderSettings.Directions.LEFT_TO_RIGHT
import ani.dantotsu.settings.CurrentReaderSettings.Directions.RIGHT_TO_LEFT
import ani.dantotsu.settings.CurrentReaderSettings.Directions.TOP_TO_BOTTOM
import ani.dantotsu.settings.CurrentReaderSettings.DualPageModes.Automatic
import ani.dantotsu.settings.CurrentReaderSettings.DualPageModes.Force
import ani.dantotsu.settings.CurrentReaderSettings.DualPageModes.No
import ani.dantotsu.settings.CurrentReaderSettings.Layouts.CONTINUOUS_PAGED
import ani.dantotsu.settings.CurrentReaderSettings.Layouts.PAGED
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.showSystemBarsRetractView
import ani.dantotsu.snackString
import ani.dantotsu.themes.ThemeManager
import ani.dantotsu.tryWith
import ani.dantotsu.util.customAlertDialog
import com.alexvasilkov.gestures.views.GestureFrameLayout
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.Timer
import java.util.TimerTask
import kotlin.math.min
import kotlin.properties.Delegates

class MangaReaderActivity : AppCompatActivity() {
    private val mangaCache = Injekt.get<MangaCache>()

    private lateinit var binding: ActivityMangaReaderBinding
    private val model: MediaDetailsViewModel by viewModels()
    private val scope = lifecycleScope

    var defaultSettings = CurrentReaderSettings()

    private lateinit var media: Media
    private lateinit var chapter: MangaChapter
    private lateinit var chapters: MutableMap<String, MangaChapter>
    private lateinit var chaptersArr: List<String>
    private lateinit var chaptersTitleArr: ArrayList<String>
    private var currentChapterIndex = 0

    private var isContVisible = false
    private var showProgressDialog = true

    private var maxChapterPage = 0L
    private var currentChapterPage = 0L

    private var notchHeight: Int? = null

    private var imageAdapter: BaseImageAdapter? = null

    var sliding = false
    var isAnimating = false

    // Auto-scroll
    private var autoScrollJob: Job? = null
    private var isUserScrolling = false

    // Continuous layouts move on to the next chapter by themselves at the end of a chapter,
    // instead of needing the overscroll pull. Reset whenever a chapter is (re)applied.
    private var movedForward = false
    private var autoAdvanced = false

    private val directionRLBT
        get() = defaultSettings.direction == RIGHT_TO_LEFT
                || defaultSettings.direction == BOTTOM_TO_TOP
    private val directionPagedBT
        get() = defaultSettings.layout == CurrentReaderSettings.Layouts.PAGED
                && defaultSettings.direction == CurrentReaderSettings.Directions.BOTTOM_TO_TOP

    override fun onAttachedToWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !PrefManager.getVal<Boolean>(PrefName.ShowSystemBars)) {
            val displayCutout = window.decorView.rootWindowInsets.displayCutout
            if (displayCutout != null) {
                if (displayCutout.boundingRects.size > 0) {
                    notchHeight = min(
                        displayCutout.boundingRects[0].width(),
                        displayCutout.boundingRects[0].height()
                    )
                    checkNotch()
                }
            }
        }
        super.onAttachedToWindow()
    }

    private fun checkNotch() {
        binding.mangaReaderTopLayout.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = notchHeight ?: return
        }
    }

    private fun hideSystemBars() {
        if (PrefManager.getVal(PrefName.ShowSystemBars))
            showSystemBarsRetractView()
        else
            hideSystemBarsExtendView()
    }

    override fun onDestroy() {
        stopAutoScroll()
        mangaCache.clear()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager(this).applyTheme()
        binding = ActivityMangaReaderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.mangaReaderBack.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }



        defaultSettings = loadReaderSettings("reader_settings") ?: defaultSettings

        onBackPressedDispatcher.addCallback(this) {
            if (!::media.isInitialized) {
                finish()
                return@addCallback
            }
            val chapter =
                (MediaNameAdapter.findChapterNumber(media.manga!!.selectedChapter!!.number)
                    ?.minus(1L) ?: 0).toString()
            if (chapter == "0.0" && PrefManager.getVal(PrefName.ChapterZeroReader)
                // Not asking individually or incognito
                && !showProgressDialog && !PrefManager.getVal<Boolean>(PrefName.Incognito)
                // Not ...opted out ...already? Somehow?
                && PrefManager.getCustomVal("${media.id}_save_progress", true)
                //  Allowing Doujin updates or not one
                && if (media.isAdult) PrefManager.getVal(PrefName.UpdateForHReader) else true
            ) {
                updateProgress(media, chapter)
                exitReader()
            } else {
                progress { exitReader() }
            }
        }

        controllerDuration = (PrefManager.getVal<Float>(PrefName.AnimationSpeed) * 200).toLong()

        hideSystemBars()

        var pageSliderTimer = Timer()
        fun pageSliderHide() {
            pageSliderTimer.cancel()
            pageSliderTimer.purge()
            val timerTask: TimerTask = object : TimerTask() {
                override fun run() {
                    binding.mangaReaderCont.post {
                        sliding = false
                        handleController(false)
                    }
                }
            }
            pageSliderTimer = Timer()
            pageSliderTimer.schedule(timerTask, 3000)
        }

        binding.mangaReaderSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                sliding = true
                val index = readerPosition(value.toInt(), maxChapterPage.toInt(),
                    imageAdapter is DualPageAdapter, directionPagedBT)
                if (defaultSettings.layout != PAGED) binding.mangaReaderRecycler.scrollToPosition(index)
                else binding.mangaReaderPager.currentItem = index
                pageSliderHide()
            }
        }

        fun unavailable() {
            android.widget.Toast.makeText(this, R.string.reader_restore_failure, android.widget.Toast.LENGTH_LONG).show()
            finish()
        }
        media = model.getMedia().value ?: MediaSingleton.media?.also { MediaSingleton.media = null }
            ?: return unavailable()
        model.setMedia(media)
        @Suppress("UNCHECKED_CAST")
        val list = (PrefManager.getNullableCustomVal(
            "continueMangaList",
            listOf<Int>(),
            List::class.java
        ) as List<Int>).toMutableList()
        if (list.contains(media.id)) list.remove(media.id)
        list.add(media.id)

        PrefManager.setCustomVal("continueMangaList", list)
        if (PrefManager.getVal(PrefName.AutoDetectWebtoon) && media.countryOfOrigin != "JP") applyWebtoon(
            defaultSettings
        )
        defaultSettings = loadReaderSettings("${media.id}_current_settings") ?: defaultSettings

        chapters = media.manga?.chapters ?: return unavailable()
        val key = media.manga?.selectedChapter?.uniqueNumber() ?: return unavailable()
        chapter = chapters[key] ?: return unavailable()
        val selected = media.selected ?: return unavailable()
        model.mangaReadSources = if (media.isAdult) HMangaSources else MangaSources
        val sourceName = model.mangaReadSources?.names?.getOrNull(selected.sourceIndex)
        binding.mangaReaderSource.isVisible = sourceName != null && PrefManager.getVal(PrefName.ShowSource)
        binding.mangaReaderSource.text = sourceName

        binding.mangaReaderTitle.text = media.userPreferredName

        chaptersArr = chapters.keys.toList()
        currentChapterIndex = chaptersArr.indexOf(media.manga!!.selectedChapter!!.uniqueNumber())

        chaptersTitleArr = arrayListOf()
        chapters.forEach {
            val chapter = it.value
            chaptersTitleArr.add("${if (!chapter.title.isNullOrEmpty() && chapter.title != "null") "" else "Chapter "}${chapter.number}${if (!chapter.title.isNullOrEmpty() && chapter.title != "null") " : " + chapter.title else ""}")
        }

        showProgressDialog =
            if (PrefManager.getVal(PrefName.AskIndividualReader)) PrefManager.getCustomVal(
                "${media.id}_progressDialog",
                true
            ) else false

        //Chapter Change
        fun change(index: Int) {
            mangaCache.clear()
            PrefManager.setCustomVal(
                "${media.id}_${chaptersArr[currentChapterIndex]}",
                currentChapterPage
            )
            ChapterLoaderDialog.newInstance(chapters[chaptersArr[index]]!!)
                .show(supportFragmentManager, "dialog")
        }

        //ChapterSelector
        binding.mangaReaderChapterSelect.adapter =
            NoPaddingArrayAdapter(this, R.layout.item_dropdown, chaptersTitleArr)
        binding.mangaReaderChapterSelect.setSelection(currentChapterIndex)
        binding.mangaReaderChapterSelect.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    p0: AdapterView<*>?,
                    p1: View?,
                    position: Int,
                    p3: Long
                ) {
                    if (position != currentChapterIndex) change(position)
                }

                override fun onNothingSelected(parent: AdapterView<*>) {}
            }

        binding.mangaReaderSettings.setSafeOnClickListener {
            ReaderSettingsDialogFragment.newInstance().show(supportFragmentManager, "settings")
        }

        //Next Chapter
        binding.mangaReaderNextChap.setOnClickListener {
            binding.mangaReaderNextChapter.performClick()
        }
        binding.mangaReaderNextChapter.setOnClickListener {
            if (directionRLBT) {
                if (currentChapterIndex > 0) change(currentChapterIndex - 1)
                else snackString(getString(R.string.first_chapter))
            } else {
                if (chaptersArr.size > currentChapterIndex + 1) progress {
                    change(
                        currentChapterIndex + 1
                    )
                }
                else snackString(getString(R.string.next_chapter_not_found))
            }
        }
        //Prev Chapter
        binding.mangaReaderPrevChap.setOnClickListener {
            binding.mangaReaderPreviousChapter.performClick()
        }
        binding.mangaReaderPreviousChapter.setOnClickListener {
            if (directionRLBT) {
                if (chaptersArr.size > currentChapterIndex + 1) progress {
                    change(
                        currentChapterIndex + 1
                    )
                }
                else snackString(getString(R.string.next_chapter_not_found))
            } else {
                if (currentChapterIndex > 0) change(currentChapterIndex - 1)
                else snackString(getString(R.string.first_chapter))
            }
        }

        model.getMangaChapter().observe(this) { chap ->
            if (chap != null) {
                if (chaptersArr.indexOf(chap.uniqueNumber()) > currentChapterIndex) removeCompletedDownload()
                chapter = chap
                media.manga!!.selectedChapter = chapter
                PrefManager.setCustomVal("${media.id}_current_chp", chap.number)
                currentChapterIndex = chaptersArr.indexOf(chap.uniqueNumber())
                // Keep the auto-download buffer sliding with the reader: entering a chapter
                // means the previous one is done, so queue whatever keeps the next N stored.
                lifecycleScope.launch(Dispatchers.IO) {
                    val parser = model.mangaReadSources
                        ?.get(media.selected!!.sourceIndex) as? DynamicMangaParser
                        ?: return@launch
                    val upcoming = chaptersArr.drop(currentChapterIndex + 1)
                        .mapNotNull { chapters[it] }
                    MangaAutoDownloader.topUp(
                        applicationContext, media, parser, upcoming,
                        Injekt.get<DownloadsManager>()
                    )
                }
                binding.mangaReaderChapterSelect.setSelection(currentChapterIndex)
                if (directionRLBT) {
                    binding.mangaReaderNextChap.text =
                        chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                    binding.mangaReaderPrevChap.text =
                        chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                } else {
                    binding.mangaReaderNextChap.text =
                        chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                    binding.mangaReaderPrevChap.text =
                        chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                }
                applySettings()
            }
        }

        if (model.getMangaChapter().value == null) scope.launch {
            val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) {
                model.loadMangaChapterImages(chapter, selected, media = media)
            }
            if (!loaded) unavailable()
        }
    }

    private val snapHelper = PagerSnapHelper()

    fun <T> dualPage(callback: () -> T): T? {
        return when (defaultSettings.dualPageMode) {
            No -> null
            Automatic -> {
                val orientation = resources.configuration.orientation
                if (orientation == Configuration.ORIENTATION_LANDSCAPE) callback.invoke()
                else null
            }

            Force -> callback.invoke()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun applySettings() {

        saveReaderSettings("${media.id}_current_settings", defaultSettings)
        hideSystemBars()

        //true colors
        SubsamplingScaleImageView.setPreferredBitmapConfig(
            if (defaultSettings.trueColors) Bitmap.Config.ARGB_8888
            else Bitmap.Config.RGB_565
        )

        //keep screen On
        if (defaultSettings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.mangaReaderPager.unregisterOnPageChangeCallback(pageChangeCallback)

        val legacyPage = if (chapters.values.count { it.number == chapter.number } == 1)
            PrefManager.getCustomVal("${media.id}_${chapter.number}", 1L) else 1L
        currentChapterPage = PrefManager.getCustomVal("${media.id}_${chapter.uniqueNumber()}", legacyPage)

        val chapImages = if (directionPagedBT) {
            chapter.images().reversed()
        } else {
            chapter.images()
        }

        maxChapterPage = 0
        if (chapImages.isNotEmpty()) {
            maxChapterPage = chapImages.size.toLong()
            currentChapterPage = currentChapterPage.coerceIn(1L, maxChapterPage)
            PrefManager.setCustomVal("${media.id}_${chapter.uniqueNumber()}_max", maxChapterPage)

            imageAdapter =
                dualPage { DualPageAdapter(this, chapter) } ?: ImageAdapter(this, chapter)

            if (chapImages.size > 1) {
                binding.mangaReaderSlider.apply {
                    visibility = View.VISIBLE
                    valueTo = maxChapterPage.toFloat()
                    value = clamp(currentChapterPage.toFloat(), 1f, valueTo)
                }
            } else {
                binding.mangaReaderSlider.visibility = View.GONE
            }
            binding.mangaReaderPageNumber.text =
                if (defaultSettings.hidePageNumbers) "" else "${currentChapterPage}/$maxChapterPage"

        }

        val resumeIndex = readerPosition(currentChapterPage.toInt(), maxChapterPage.toInt(),
            imageAdapter is DualPageAdapter, directionPagedBT)

        if ((defaultSettings.direction == TOP_TO_BOTTOM || defaultSettings.direction == BOTTOM_TO_TOP)) {
            binding.mangaReaderSwipy.vertical = true
            if (defaultSettings.direction == TOP_TO_BOTTOM) {
                binding.mangaReaderNextChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                binding.mangaReaderPrevChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                binding.BottomSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex + 1)
                    ?: getString(R.string.no_chapter)
                binding.TopSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex - 1)
                    ?: getString(R.string.no_chapter)
                binding.mangaReaderSwipy.onTopSwiped = {
                    binding.mangaReaderPreviousChapter.performClick()
                }
                binding.mangaReaderSwipy.onBottomSwiped = {
                    binding.mangaReaderNextChapter.performClick()
                }
            } else {
                binding.mangaReaderNextChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                binding.mangaReaderPrevChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                binding.BottomSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex - 1)
                    ?: getString(R.string.no_chapter)
                binding.TopSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex + 1)
                    ?: getString(R.string.no_chapter)
                binding.mangaReaderSwipy.onTopSwiped = {
                    binding.mangaReaderPreviousChapter.performClick()
                }
                binding.mangaReaderSwipy.onBottomSwiped = {
                    binding.mangaReaderNextChapter.performClick()
                }
            }
            binding.mangaReaderSwipy.topBeingSwiped = { value ->
                binding.TopSwipeContainer.apply {
                    alpha = value
                    translationY = -height.dp * (1 - min(value, 1f))
                }
            }
            binding.mangaReaderSwipy.bottomBeingSwiped = { value ->
                binding.BottomSwipeContainer.apply {
                    alpha = value
                    translationY = height.dp * (1 - min(value, 1f))
                }
            }
        } else {
            binding.mangaReaderSwipy.vertical = false
            if (defaultSettings.direction == RIGHT_TO_LEFT) {
                binding.mangaReaderNextChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                binding.mangaReaderPrevChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                binding.LeftSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex + 1)
                    ?: getString(R.string.no_chapter)
                binding.RightSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex - 1)
                    ?: getString(R.string.no_chapter)
            } else {
                binding.mangaReaderNextChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex + 1) ?: ""
                binding.mangaReaderPrevChap.text =
                    chaptersTitleArr.getOrNull(currentChapterIndex - 1) ?: ""
                binding.LeftSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex - 1)
                    ?: getString(R.string.no_chapter)
                binding.RightSwipeText.text = chaptersTitleArr.getOrNull(currentChapterIndex + 1)
                    ?: getString(R.string.no_chapter)
            }
            binding.mangaReaderSwipy.onLeftSwiped = {
                binding.mangaReaderPreviousChapter.performClick()
            }
            binding.mangaReaderSwipy.leftBeingSwiped = { value ->
                binding.LeftSwipeContainer.apply {
                    alpha = value
                    translationX = -width.dp * (1 - min(value, 1f))
                }
            }
            binding.mangaReaderSwipy.onRightSwiped = {
                binding.mangaReaderNextChapter.performClick()
            }
            binding.mangaReaderSwipy.rightBeingSwiped = { value ->
                binding.RightSwipeContainer.apply {
                    alpha = value
                    translationX = width.dp * (1 - min(value, 1f))
                }
            }
        }

        if (defaultSettings.layout != PAGED) {

            binding.mangaReaderRecyclerContainer.visibility = View.VISIBLE
            binding.mangaReaderRecyclerContainer.controller.settings.isRotationEnabled =
                defaultSettings.rotation

            val detector = GestureDetectorCompat(this, object : GesturesListener() {
                override fun onLongPress(e: MotionEvent) {
                    if (binding.mangaReaderRecycler.findChildViewUnder(e.x, e.y).let { child ->
                            child ?: return@let false
                            val pos = binding.mangaReaderRecycler.getChildAdapterPosition(child)
                            val callback: (ImageViewDialog) -> Unit = { dialog ->
                                if (binding.mangaReaderRecycler.getChildAdapterPosition(child) == pos)
                                    imageAdapter?.notifyItemChanged(pos)
                                binding.mangaReaderRecycler.performHapticFeedback(
                                    HapticFeedbackConstants.LONG_PRESS
                                )
                                dialog.dismiss()
                            }
                            dualPage {
                                val page =
                                    chapter.dualPages().getOrNull(pos) ?: return@dualPage false
                                val nextPage = page.second
                                if (defaultSettings.direction != LEFT_TO_RIGHT && nextPage != null)
                                    onImageLongClicked(pos * 2, nextPage, page.first, callback)
                                else
                                    onImageLongClicked(pos * 2, page.first, nextPage, callback)
                            } ?: onImageLongClicked(
                                pos,
                                chapImages.getOrNull(pos) ?: return@let false,
                                null,
                                callback
                            )
                        }
                    ) binding.mangaReaderRecycler.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    super.onLongPress(e)
                }

                override fun onSingleClick(event: MotionEvent) {
                    handleController()
                }
            })

            val manager = PreloadLinearLayoutManager(
                this,
                if (defaultSettings.direction == TOP_TO_BOTTOM || defaultSettings.direction == BOTTOM_TO_TOP)
                    RecyclerView.VERTICAL
                else
                    RecyclerView.HORIZONTAL,
                directionRLBT
            )
            manager.preloadItemCount = 6

            binding.mangaReaderPager.visibility = View.GONE

            binding.mangaReaderRecycler.apply {
                clearOnScrollListeners()
                binding.mangaReaderSwipy.child = this
                setItemViewCacheSize(6)
                adapter = imageAdapter
                layoutManager = manager
                setOnTouchListener { _, event ->
                    if (event != null)
                        tryWith { detector.onTouchEvent(event) } ?: false
                    else false
                }

                manager.setStackFromEnd(defaultSettings.direction == BOTTOM_TO_TOP)

                movedForward = false
                autoAdvanced = false
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        isUserScrolling = newState == RecyclerView.SCROLL_STATE_DRAGGING
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) maybeAutoAdvance(recyclerView)
                        super.onScrollStateChanged(recyclerView, newState)
                    }

                    override fun onScrolled(v: RecyclerView, dx: Int, dy: Int) {
                        // Forward is towards higher items: down/right, or up/left when reversed.
                        val delta = if (isVerticalReader()) dy else dx
                        if (if (directionRLBT) delta < 0 else delta > 0) movedForward = true
                        // Auto-scroll uses scrollBy, which never leaves SCROLL_STATE_IDLE.
                        if (v.scrollState == RecyclerView.SCROLL_STATE_IDLE) maybeAutoAdvance(v)
                        defaultSettings.apply {
                            if (
                                ((direction == TOP_TO_BOTTOM || direction == BOTTOM_TO_TOP)
                                        && (!v.canScrollVertically(-1) || !v.canScrollVertically(1)))
                                ||
                                ((direction == LEFT_TO_RIGHT || direction == RIGHT_TO_LEFT)
                                        && (!v.canScrollHorizontally(-1) || !v.canScrollHorizontally(
                                    1
                                )))
                            ) {
                                handleController(true)
                            } else handleController(false)
                        }
                        updatePageNumber(
                            manager.findLastVisibleItemPosition().toLong() * (dualPage { 2 }
                                ?: 1) + 1)
                        super.onScrolled(v, dx, dy)
                    }
                })
                if ((defaultSettings.direction == TOP_TO_BOTTOM || defaultSettings.direction == BOTTOM_TO_TOP))
                    updatePadding(0, 128f.px, 0, 128f.px)
                else
                    updatePadding(128f.px, 0, 128f.px, 0)

                snapHelper.attachToRecyclerView(
                    if (defaultSettings.layout == CONTINUOUS_PAGED) this
                    else null
                )

                onVolumeUp = {
                    if ((defaultSettings.direction == TOP_TO_BOTTOM || defaultSettings.direction == BOTTOM_TO_TOP))
                        smoothScrollBy(0, -500)
                    else
                        smoothScrollBy(-500, 0)
                }

                onVolumeDown = {
                    if ((defaultSettings.direction == TOP_TO_BOTTOM || defaultSettings.direction == BOTTOM_TO_TOP))
                        smoothScrollBy(0, 500)
                    else
                        smoothScrollBy(500, 0)
                }

                scrollToPosition(resumeIndex)
            }
        } else {
            binding.mangaReaderRecyclerContainer.visibility = View.GONE
            binding.mangaReaderPager.apply {
                binding.mangaReaderSwipy.child = this
                visibility = View.VISIBLE
                adapter = imageAdapter
                layoutDirection =
                    if (directionRLBT) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                orientation =
                    if (defaultSettings.direction == LEFT_TO_RIGHT || defaultSettings.direction == RIGHT_TO_LEFT)
                        ViewPager2.ORIENTATION_HORIZONTAL
                    else ViewPager2.ORIENTATION_VERTICAL
                registerOnPageChangeCallback(pageChangeCallback)
                offscreenPageLimit = 6

                setCurrentItem(resumeIndex, false)
            }
            onVolumeUp = {
                binding.mangaReaderPager.currentItem -= 1
            }
            onVolumeDown = {
                binding.mangaReaderPager.currentItem += 1
            }
        }
        // Start or stop auto-scroll whenever settings are applied
        startAutoScroll()
    }

    fun bindDeleteAfterReading(toggle: android.widget.CompoundButton) =
        MangaAutoDownloader.bindDeleteAfterReading(toggle, media.id)

    private fun exitReader() {
        removeCompletedDownload()
        finish()
    }

    private fun removeCompletedDownload() {
        if (!::chapter.isInitialized || !MangaAutoDownloader.deleteAfterReading(media.id) ||
            PrefManager.getVal<Boolean>(PrefName.Incognito)) return
        val adapter = imageAdapter ?: return
        val last = readerPosition(maxChapterPage.toInt(), maxChapterPage.toInt(),
            adapter is DualPageAdapter, directionPagedBT)
        val list = if (defaultSettings.layout == PAGED) {
            val pager = binding.mangaReaderPager
            if (pager.currentItem != last) return
            pager.getChildAt(0) as? RecyclerView ?: return
        } else {
            val rv = binding.mangaReaderRecycler
            val forward = if (directionRLBT) -1 else 1
            if (if (isVerticalReader()) rv.canScrollVertically(forward)
                else rv.canScrollHorizontally(forward)) return
            rv
        }
        val finalView = list.layoutManager?.findViewByPosition(last) ?: return
        if (list.adapter !== adapter ||
            finalView.findViewById<View>(R.id.imgProgImageNoGestures)?.isShown != true ||
            finalView.findViewById<View>(R.id.imgProgProgress)?.visibility != View.GONE ||
            finalView.findViewById<View>(R.id.pageRetry)?.visibility != View.GONE) return

        val pages = chapter.images().map { it.url.url }.toSet()
        if (pages.isEmpty() || pages.any { !it.startsWith("content://") }) return
        val manager = Injekt.get<DownloadsManager>()
        val title = media.mainName().findValidName()
        val name = (chapter.title ?: chapter.number).findValidName()
        val entry = manager.mangaDownloadedTypes.singleOrNull {
            chapter.link == it.titleName + "/" + it.chapterName ||
                (it.titleName == title && it.chapterName == name)
        } ?: return
        manager.removeFinishedChapter(media.id, chapter.uniqueNumber(), entry.titleName, entry.chapterName, pages)
    }

    private fun isVerticalReader() = defaultSettings.direction == TOP_TO_BOTTOM ||
            defaultSettings.direction == BOTTOM_TO_TOP

    /**
     * Opens the next chapter once the reader has scrolled to the end of this one and the last
     * page has finished loading, so continuous reading needs no overscroll pull.
     */
    private fun maybeAutoAdvance(rv: RecyclerView) {
        if (autoAdvanced || !movedForward || defaultSettings.layout == PAGED) return
        val forward = if (directionRLBT) -1 else 1
        val atEnd = if (isVerticalReader()) !rv.canScrollVertically(forward)
        else !rv.canScrollHorizontally(forward)
        if (!atEnd) return
        val last = (rv.adapter?.itemCount ?: return) - 1
        if (last < 0) return
        val lastView = rv.layoutManager?.findViewByPosition(last) ?: return
        // Still showing the loading spinner: the page would be skipped unseen.
        if (lastView.findViewById<View>(R.id.imgProgProgress)?.visibility == View.VISIBLE) return
        if (lastView.findViewById<View>(R.id.pageRetry)?.visibility == View.VISIBLE) return
        if (chaptersArr.size <= currentChapterIndex + 1) return
        autoAdvanced = true
        // The "next" button is mirrored for reversed directions; use whichever moves forward.
        if (directionRLBT) binding.mangaReaderPreviousChapter.performClick()
        else binding.mangaReaderNextChapter.performClick()
    }

    // ── Auto-scroll ──────────────────────────────────────────────────────────

    /** Starts or restarts the auto-scroll coroutine based on current settings. */
    fun startAutoScroll() {
        stopAutoScroll()
        if (!defaultSettings.autoScroll) return
        val isVertical = defaultSettings.direction ==
                ani.dantotsu.settings.CurrentReaderSettings.Directions.TOP_TO_BOTTOM ||
                defaultSettings.direction ==
                ani.dantotsu.settings.CurrentReaderSettings.Directions.BOTTOM_TO_TOP
        val isReverse = defaultSettings.direction ==
                ani.dantotsu.settings.CurrentReaderSettings.Directions.BOTTOM_TO_TOP ||
                defaultSettings.direction ==
                ani.dantotsu.settings.CurrentReaderSettings.Directions.RIGHT_TO_LEFT
        // px per frame (targeting ~60fps = 16ms delay). Speed 1.0 ≈ 2 px/frame.
        val pxPerFrame = (defaultSettings.autoScrollSpeed * 2f).toInt().coerceAtLeast(1)
        autoScrollJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                if (!isUserScrolling) {
                    val dx = if (isVertical) 0 else if (isReverse) -pxPerFrame else pxPerFrame
                    val dy = if (!isVertical) 0 else if (isReverse) -pxPerFrame else pxPerFrame
                    binding.mangaReaderRecycler.scrollBy(dx, dy)
                }
                delay(16L)
            }
        }
    }

    /** Cancels the auto-scroll coroutine. */
    fun stopAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    // ─────────────────────────────────────────────────────────────────────────

    private var onVolumeUp: (() -> Unit)? = null
    private var onVolumeDown: (() -> Unit)? = null
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KEYCODE_VOLUME_UP, KEYCODE_DPAD_UP, KEYCODE_PAGE_UP -> {
                if (event.keyCode == KEYCODE_VOLUME_UP)
                    if (!defaultSettings.volumeButtons)
                        return false
                if (event.action == ACTION_DOWN) {
                    onVolumeUp?.invoke()
                    true
                } else false
            }

            KEYCODE_VOLUME_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_PAGE_DOWN -> {
                if (event.keyCode == KEYCODE_VOLUME_DOWN)
                    if (!defaultSettings.volumeButtons)
                        return false
                if (event.action == ACTION_DOWN) {
                    onVolumeDown?.invoke()
                    true
                } else false
            }

            else -> {
                super.dispatchKeyEvent(event)
            }
        }
    }

    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            updatePageNumber(position.toLong() * (dualPage { 2 } ?: 1) + 1)
            handleController(position == 0 || position + 1 >= (imageAdapter?.itemCount ?: 0))
            super.onPageSelected(position)
        }
    }

    private val overshoot = OvershootInterpolator(1.4f)
    private var controllerDuration by Delegates.notNull<Long>()
    private var goneTimer = Timer()
    fun gone() {
        goneTimer.cancel()
        goneTimer.purge()
        val timerTask: TimerTask = object : TimerTask() {
            override fun run() {
                if (!isContVisible) binding.mangaReaderCont.post {
                    binding.mangaReaderCont.visibility = View.GONE
                    isAnimating = false
                }
            }
        }
        goneTimer = Timer()
        goneTimer.schedule(timerTask, controllerDuration)
    }

    enum class PressPos {
        LEFT, RIGHT, CENTER
    }

    fun handleController(shouldShow: Boolean? = null, event: MotionEvent? = null) {
        var pressLocation = PressPos.CENTER
        if (!sliding) {
            if (event != null && defaultSettings.layout == PAGED) {
                if (event.action != MotionEvent.ACTION_UP) return
                val x = event.rawX.toInt()
                val y = event.rawY.toInt()
                val screenWidth = Resources.getSystem().displayMetrics.widthPixels
                //if in the 1st 1/5th of the screen width, left and lower than 1/5th of the screen height, left
                if (screenWidth / 5 in x + 1..<y) {
                    pressLocation = if (defaultSettings.direction == RIGHT_TO_LEFT) {
                        PressPos.RIGHT
                    } else {
                        PressPos.LEFT
                    }
                }
                //if in the last 1/5th of the screen width, right and lower than 1/5th of the screen height, right
                else if (x > screenWidth - screenWidth / 5 && y > screenWidth / 5) {
                    pressLocation = if (defaultSettings.direction == RIGHT_TO_LEFT) {
                        PressPos.LEFT
                    } else {
                        PressPos.RIGHT
                    }
                }
            }

            // if pressLocation is left or right go to previous or next page (paged mode only)
            if (pressLocation == PressPos.LEFT) {

                if (binding.mangaReaderPager.currentItem > 0) {
                    //if  the current images zoomed in, go back to normal before going to previous page
                    if (imageAdapter?.isZoomed() == true) {
                        imageAdapter?.setZoom(1f)
                    }
                    binding.mangaReaderPager.currentItem -= 1
                    return
                }

            } else if (pressLocation == PressPos.RIGHT) {
                if (binding.mangaReaderPager.currentItem < (imageAdapter?.itemCount ?: 0) - 1) {
                    //if  the current images zoomed in, go back to normal before going to next page
                    if (imageAdapter?.isZoomed() == true) {
                        imageAdapter?.setZoom(1f)
                    }
                    //if right to left, go to previous page
                    binding.mangaReaderPager.currentItem += 1
                    return
                }
            }

            if (!PrefManager.getVal<Boolean>(PrefName.ShowSystemBars)) {
                hideSystemBars()
                checkNotch()
            }
            // Hide the scrollbar completely
            if (defaultSettings.hideScrollBar) {
                binding.mangaReaderSliderContainer.visibility = View.GONE
            } else {
                if (defaultSettings.horizontalScrollBar) {
                    binding.mangaReaderSliderContainer.updateLayoutParams {
                        height = ViewGroup.LayoutParams.WRAP_CONTENT
                        width = ViewGroup.LayoutParams.WRAP_CONTENT
                    }

                    binding.mangaReaderSlider.apply {
                        updateLayoutParams<ViewGroup.MarginLayoutParams> {
                            width = ViewGroup.LayoutParams.MATCH_PARENT
                        }
                        rotation = 0f
                    }

                } else {
                    binding.mangaReaderSliderContainer.updateLayoutParams {
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                        width = 48f.px
                    }

                    binding.mangaReaderSlider.apply {
                        updateLayoutParams {
                            width = binding.mangaReaderSliderContainer.height - 16f.px
                        }
                        rotation = 90f
                    }
                }
                binding.mangaReaderSliderContainer.visibility = View.VISIBLE
            }
            //horizontal scrollbar
            if (defaultSettings.horizontalScrollBar) {
                binding.mangaReaderSliderContainer.updateLayoutParams {
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    width = ViewGroup.LayoutParams.WRAP_CONTENT
                }

                binding.mangaReaderSlider.apply {
                    updateLayoutParams<ViewGroup.MarginLayoutParams> {
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    rotation = 0f
                }

            } else {
                binding.mangaReaderSliderContainer.updateLayoutParams {
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                    width = 48f.px
                }

                binding.mangaReaderSlider.apply {
                    updateLayoutParams {
                        width = binding.mangaReaderSliderContainer.height - 16f.px
                    }
                    rotation = 90f
                }
            }
            binding.mangaReaderSlider.layoutDirection =
                if (directionRLBT)
                    View.LAYOUT_DIRECTION_RTL
                else
                    View.LAYOUT_DIRECTION_LTR
            shouldShow?.apply { isContVisible = !this }
            if (isContVisible) {
                isContVisible = false
                if (!isAnimating) {
                    isAnimating = true
                    ObjectAnimator.ofFloat(binding.mangaReaderCont, "alpha", 1f, 0f)
                        .setDuration(controllerDuration).start()
                    ObjectAnimator.ofFloat(
                        binding.mangaReaderBottomLayout,
                        "translationY",
                        0f,
                        128f
                    )
                        .apply { interpolator = overshoot;duration = controllerDuration;start() }
                    ObjectAnimator.ofFloat(binding.mangaReaderTopLayout, "translationY", 0f, -128f)
                        .apply { interpolator = overshoot;duration = controllerDuration;start() }
                }
                gone()
            } else {
                isContVisible = true
                binding.mangaReaderCont.visibility = View.VISIBLE
                ObjectAnimator.ofFloat(binding.mangaReaderCont, "alpha", 0f, 1f)
                    .setDuration(controllerDuration).start()
                ObjectAnimator.ofFloat(binding.mangaReaderTopLayout, "translationY", -128f, 0f)
                    .apply { interpolator = overshoot;duration = controllerDuration;start() }
                ObjectAnimator.ofFloat(binding.mangaReaderBottomLayout, "translationY", 128f, 0f)
                    .apply { interpolator = overshoot;duration = controllerDuration;start() }
            }
        }
    }

    private var loading = false
    fun updatePageNumber(pageNumber: Long) {
        if (pageNumber !in 1L..maxChapterPage) return
        var page = pageNumber
        if (directionPagedBT) {
            page = maxChapterPage - pageNumber + 1
        }
        if (currentChapterPage != page) {
            currentChapterPage = page
            PrefManager.setCustomVal("${media.id}_${chapter.uniqueNumber()}", page)
            binding.mangaReaderPageNumber.text =
                if (defaultSettings.hidePageNumbers) "" else "${currentChapterPage}/$maxChapterPage"
            if (!sliding) binding.mangaReaderSlider.apply {
                value = clamp(currentChapterPage.toFloat(), 1f, valueTo)
            }
        }
        if (maxChapterPage - currentChapterPage <= 1 && !loading) {
            val next = chaptersArr.getOrNull(currentChapterIndex + 1)?.let { chapters[it] } ?: return
            if (next.images().isNotEmpty()) return
            val selected = media.selected ?: return
            loading = true
            scope.launch {
                try {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        model.loadMangaChapterImages(next, selected, false, media)
                    }
                } finally {
                    loading = false
                }
            }
        }
    }

    private fun progress(runnable: Runnable) {
        if (maxChapterPage - currentChapterPage <= 1 && Anilist.userid != null) {
            showProgressDialog =
                if (PrefManager.getVal(PrefName.AskIndividualReader)) PrefManager.getCustomVal(
                    "${media.id}_progressDialog",
                    true
                )
                else false
            val incognito: Boolean = PrefManager.getVal(PrefName.Incognito)
            if (showProgressDialog && !incognito) {

                val dialogView = layoutInflater.inflate(R.layout.item_custom_dialog, null)
                val checkbox = dialogView.findViewById<CheckBox>(R.id.dialog_checkbox)
                checkbox.text = getString(R.string.dont_ask_again, media.userPreferredName)
                checkbox.setOnCheckedChangeListener { _, isChecked ->
                    PrefManager.setCustomVal("${media.id}_progressDialog", !isChecked)
                    showProgressDialog = !isChecked
                }
                customAlertDialog().apply {
                    setTitle(R.string.title_update_progress)
                    setCustomView(dialogView)
                    setCancelable(false)
                    setPosButton(R.string.yes) {
                        PrefManager.setCustomVal("${media.id}_save_progress", true)
                        updateProgress(
                            media,
                            MediaNameAdapter.findChapterNumber(media.manga!!.selectedChapter!!.number)
                                .toString()
                        )
                        runnable.run()
                    }
                    setNegButton(R.string.no) {
                        PrefManager.setCustomVal("${media.id}_save_progress", false)
                        runnable.run()
                    }
                    setOnCancelListener { hideSystemBars() }
                    show()

                }
            } else {
                if (!incognito && PrefManager.getCustomVal(
                        "${media.id}_save_progress",
                        true
                    ) && if (media.isAdult) PrefManager.getVal(PrefName.UpdateForHReader) else true
                )
                    updateProgress(
                        media,
                        MediaNameAdapter.findChapterNumber(media.manga!!.selectedChapter!!.number)
                            .toString()
                    )
                runnable.run()
            }
        } else {
            runnable.run()
        }
    }


    @Suppress("UNCHECKED_CAST")
    private fun <T> loadReaderSettings(
        fileName: String,
        context: Context? = null,
        toast: Boolean = true
    ): T? {
        val a = context ?: currContext()
        try {
            if (a?.fileList() != null)
                if (fileName in a.fileList()) {
                    val fileIS: FileInputStream = a.openFileInput(fileName)
                    val objIS = ObjectInputStream(fileIS)
                    val data = objIS.readObject() as T
                    objIS.close()
                    fileIS.close()
                    return data
                }
        } catch (e: Exception) {
            if (toast) snackString(a?.getString(R.string.error_loading_data, fileName))
            //try to delete the file
            try {
                a?.deleteFile(fileName)
            } catch (e: Exception) {
                Injekt.get<CrashlyticsInterface>().log("Failed to delete file $fileName")
                Injekt.get<CrashlyticsInterface>().logException(e)
            }
            e.printStackTrace()
        }
        return null
    }

    private fun saveReaderSettings(fileName: String, data: Any?, context: Context? = null) {
        tryWith {
            val a = context ?: currContext()
            if (a != null) {
                val fos: FileOutputStream = a.openFileOutput(fileName, Context.MODE_PRIVATE)
                val os = ObjectOutputStream(fos)
                os.writeObject(data)
                os.close()
                fos.close()
            }
        }
    }

    fun getTransformation(mangaImage: MangaImage): BitmapTransformation? {
        return model.loadTransformation(mangaImage, media.selected!!.sourceIndex)
    }

    fun onImageLongClicked(
        pos: Int,
        img1: MangaImage,
        img2: MangaImage?,
        callback: ((ImageViewDialog) -> Unit)? = null
    ): Boolean {
        if (!defaultSettings.longClickImage) return false
        val title = "(Page ${pos + 1}${if (img2 != null) "-${pos + 2}" else ""}) ${
            chaptersTitleArr.getOrNull(currentChapterIndex)?.replace(" : ", " - ") ?: ""
        } [${media.userPreferredName}]"

        ImageViewDialog.newInstance(title, img1.url, true, img2?.url).apply {
            val transforms1 = mutableListOf<BitmapTransformation>()
            val parserTransformation1 = getTransformation(img1)
            if (parserTransformation1 != null) transforms1.add(parserTransformation1)
            val transforms2 = mutableListOf<BitmapTransformation>()
            if (img2 != null) {
                val parserTransformation2 = getTransformation(img2)
                if (parserTransformation2 != null) transforms2.add(parserTransformation2)
            }
            val threshold = defaultSettings.cropBorderThreshold
            if (defaultSettings.cropBorders) {
                transforms1.add(RemoveBordersTransformation(true, threshold))
                transforms1.add(RemoveBordersTransformation(false, threshold))
                if (img2 != null) {
                    transforms2.add(RemoveBordersTransformation(true, threshold))
                    transforms2.add(RemoveBordersTransformation(false, threshold))
                }
            }
            trans1 = transforms1.ifEmpty { null }
            trans2 = transforms2.ifEmpty { null }
            onReloadPressed = callback
            show(supportFragmentManager, "image")
        }
        return true
    }
}
