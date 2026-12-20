package ani.dantotsu.media.manga.mangareader

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import ani.dantotsu.BottomSheetDialogFragment
import ani.dantotsu.R
import ani.dantotsu.databinding.BottomSheetSelectorBinding
import ani.dantotsu.getThemeColor
import ani.dantotsu.media.MediaDetailsViewModel
import ani.dantotsu.media.MediaSingleton
import ani.dantotsu.media.manga.MangaChapter
import ani.dantotsu.others.getSerialized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.Serializable

class ChapterLoaderDialog : BottomSheetDialogFragment() {
    private var _binding: BottomSheetSelectorBinding? = null
    private val binding get() = _binding!!

    val model: MediaDetailsViewModel by activityViewModels()

    private val launch: Boolean by lazy { arguments?.getBoolean("launch", false) ?: false }
    private val chp: MangaChapter by lazy { arguments?.getSerialized("next")!! }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.selectorAutoListContainer.visibility = View.VISIBLE
        binding.selectorListContainer.visibility = View.GONE
        binding.selectorCancel.setOnClickListener { dismiss() }
        var started = false
        model.getMedia().observe(viewLifecycleOwner) { m ->
            if (m == null || started) return@observe
            started = true
            val chapter = m.manga?.chapters?.get(chp.uniqueNumber()) ?: chp
            fun load() {
                binding.selectorTitle.text = getString(R.string.loading_chap_number, chapter.number)
                binding.chapterLoading.visibility = View.VISIBLE
                binding.selectorAutoText.text = chapter.title
                binding.selectorAutoText.isEnabled = false
                viewLifecycleOwner.lifecycleScope.launch {
                    val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        m.selected?.let { model.loadMangaChapterImages(chapter, it, media = m) } == true
                    }
                    if (!ok) {
                        binding.chapterLoading.visibility = View.GONE
                        binding.selectorTitle.text = getString(R.string.chapter_load_failure, chapter.number)
                        binding.selectorAutoText.apply {
                            setText(R.string.offline_retry)
                            isEnabled = true
                            setOnClickListener { load() }
                        }
                        return@launch
                    }
                    if (this@ChapterLoaderDialog.launch) {
                        m.manga?.selectedChapter = chapter
                        MediaSingleton.media = m
                        startActivity(Intent(requireActivity(), MangaReaderActivity::class.java))
                    }
                    dismissAllowingStateLoss()
                }
            }
            load()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetSelectorBinding.inflate(inflater, container, false)
        val window = dialog?.window
        window?.statusBarColor = Color.TRANSPARENT
        window?.navigationBarColor =
            requireContext().getThemeColor(com.google.android.material.R.attr.colorSurface)
        return binding.root
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        fun newInstance(next: MangaChapter, launch: Boolean = false) = ChapterLoaderDialog().apply {
            arguments = bundleOf("next" to next as Serializable, "launch" to launch)
        }
    }
}