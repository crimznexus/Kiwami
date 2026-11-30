package ani.dantotsu.offline

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import ani.dantotsu.R
import ani.dantotsu.databinding.FragmentOfflineBinding
import ani.dantotsu.home.NoInternet
import ani.dantotsu.isOnline
import ani.dantotsu.navBarHeight
import ani.dantotsu.statusBarHeight
import ani.dantotsu.util.TvUtils

/**
 * Home tab of the offline screen. Says why Kiwami is offline, shows what is downloaded (each
 * button opens that tab), and offers the way back online: "Retry" while there is no connection,
 * "Go online" once there is one (or when Offline mode was switched on by hand).
 */
class OfflineFragment : Fragment() {
    private var _binding: FragmentOfflineBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOfflineBinding.inflate(inflater, container, false)
        binding.refreshContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = statusBarHeight
            bottomMargin = navBarHeight
        }
        binding.offlineAnimeButton.setOnClickListener { (activity as? NoInternet)?.showTab(0) }
        binding.offlineMangaButton.setOnClickListener { (activity as? NoInternet)?.showTab(2) }
        binding.offlineMangaButton.isVisible = TvUtils.supportsManga(requireContext())
        binding.refreshButton.setOnClickListener { OfflineMode.exit(requireActivity()) }
        OfflineMode.observeConnection(requireContext(), viewLifecycleOwner) { render() }
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val b = _binding ?: return
        val online = isOnline(requireContext())
        val forced = OfflineMode.isForced
        b.offlineTitle.setText(
            when {
                forced -> R.string.offline_mode_on
                online -> R.string.offline_connection_back
                else -> R.string.no_internet_connection
            }
        )
        b.offlineMessage.setText(
            if (forced) R.string.offline_mode_on_message else R.string.offline_message
        )
        b.refreshButton.setText(if (online || forced) R.string.offline_go_online else R.string.offline_retry)
        b.refreshButton.setIconResource(
            if (online || forced) R.drawable.ic_round_arrow_back_ios_new_24 else R.drawable.ic_round_refresh_24
        )
        val (anime, reading) = OfflineMode.downloadCounts()
        b.offlineAnimeButton.text = getString(R.string.offline_downloaded_anime, anime)
        b.offlineMangaButton.text = getString(R.string.offline_downloaded_manga, reading)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
