package ani.dantotsu.settings

import ani.dantotsu.connections.anilist.CustomListStore
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import ani.dantotsu.R
import ani.dantotsu.connections.anilist.Anilist
import ani.dantotsu.connections.anilist.Anilist.activityMergeTimeMap
import ani.dantotsu.connections.anilist.Anilist.rowOrderMap
import ani.dantotsu.connections.anilist.Anilist.scoreFormats
import ani.dantotsu.connections.anilist.Anilist.staffNameLang
import ani.dantotsu.connections.anilist.Anilist.titleLang
import ani.dantotsu.connections.anilist.AnilistMutations
import ani.dantotsu.connections.anilist.api.ScoreFormat
import ani.dantotsu.connections.anilist.api.UserStaffNameLanguage
import ani.dantotsu.connections.anilist.api.UserTitleLanguage
import ani.dantotsu.databinding.ActivitySettingsAnilistBinding
import ani.dantotsu.initActivity
import ani.dantotsu.navBarHeight
import ani.dantotsu.restartApp
import ani.dantotsu.statusBarHeight
import ani.dantotsu.themes.ThemeManager
import ani.dantotsu.toast
import ani.dantotsu.util.customAlertDialog
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class AnilistSettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySettingsAnilistBinding
    private lateinit var anilistMutations: AnilistMutations

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager(this).applyTheme()
        initActivity(this)
        val context = this
        binding = ActivitySettingsAnilistBinding.inflate(layoutInflater)
        setContentView(binding.root)

        anilistMutations = AnilistMutations()

        binding.apply {
            settingsAnilistLayout.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = statusBarHeight
                bottomMargin = navBarHeight
            }
            binding.anilistSettingsBack.setOnClickListener {
                onBackPressedDispatcher.onBackPressed()
            }

            val currentTitleLang = Anilist.titleLanguage
            val titleFormat = UserTitleLanguage.entries.firstOrNull { it.name == currentTitleLang }
                ?: UserTitleLanguage.ENGLISH

            settingsAnilistTitleLanguage.setText(titleLang[titleFormat.ordinal])
            settingsAnilistTitleLanguage.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, titleLang)
            )
            settingsAnilistTitleLanguage.setOnItemClickListener { _, _, i, _ ->
                val selectedLanguage = when (i) {
                    0 -> "ENGLISH"
                    1 -> "ROMAJI"
                    2 -> "NATIVE"
                    else -> "ENGLISH"
                }
                lifecycleScope.launch {
                    anilistMutations.updateSettings(titleLanguage = selectedLanguage)
                    Anilist.titleLanguage = selectedLanguage
                    restartApp()
                }
                settingsAnilistTitleLanguage.clearFocus()
            }

            val currentStaffNameLang = Anilist.staffNameLanguage
            val staffNameFormat =
                UserStaffNameLanguage.entries.firstOrNull { it.name == currentStaffNameLang }
                    ?: UserStaffNameLanguage.ROMAJI_WESTERN

            settingsAnilistStaffLanguage.setText(staffNameLang[staffNameFormat.ordinal])
            settingsAnilistStaffLanguage.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, staffNameLang)
            )
            settingsAnilistStaffLanguage.setOnItemClickListener { _, _, i, _ ->
                val selectedLanguage = when (i) {
                    0 -> "ROMAJI_WESTERN"
                    1 -> "ROMAJI"
                    2 -> "NATIVE"
                    else -> "ROMAJI_WESTERN"
                }
                lifecycleScope.launch {
                    anilistMutations.updateSettings(staffNameLanguage = selectedLanguage)
                    Anilist.staffNameLanguage = selectedLanguage
                    restartApp()
                }
                settingsAnilistStaffLanguage.clearFocus()
            }

            val currentMergeTimeDisplay =
                activityMergeTimeMap.entries.firstOrNull { it.value == Anilist.activityMergeTime }?.key
                    ?: "${Anilist.activityMergeTime} mins"
            settingsAnilistActivityMergeTime.setText(currentMergeTimeDisplay)
            settingsAnilistActivityMergeTime.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, activityMergeTimeMap.keys.toList())
            )
            settingsAnilistActivityMergeTime.setOnItemClickListener { _, _, i, _ ->
                val selectedDisplayTime = activityMergeTimeMap.keys.toList()[i]
                val selectedApiTime = activityMergeTimeMap[selectedDisplayTime] ?: 0
                lifecycleScope.launch {
                    anilistMutations.updateSettings(activityMergeTime = selectedApiTime)
                    Anilist.activityMergeTime = selectedApiTime
                    restartApp()
                }
                settingsAnilistActivityMergeTime.clearFocus()
            }

            val currentScoreFormat = Anilist.scoreFormat
            val scoreFormat = ScoreFormat.entries.firstOrNull { it.name == currentScoreFormat }
                ?: ScoreFormat.POINT_100
            settingsAnilistScoreFormat.setText(scoreFormats[scoreFormat.ordinal])
            settingsAnilistScoreFormat.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, scoreFormats)
            )
            settingsAnilistScoreFormat.setOnItemClickListener { _, _, i, _ ->
                val selectedFormat = when (i) {
                    0 -> "POINT_100"
                    1 -> "POINT_10_DECIMAL"
                    2 -> "POINT_10"
                    3 -> "POINT_5"
                    4 -> "POINT_3"
                    else -> "POINT_100"
                }
                lifecycleScope.launch {
                    anilistMutations.updateSettings(scoreFormat = selectedFormat)
                    Anilist.scoreFormat = selectedFormat
                    restartApp()
                }
                settingsAnilistScoreFormat.clearFocus()
            }

            val currentRowOrder =
                rowOrderMap.entries.firstOrNull { it.value == Anilist.rowOrder }?.key ?: "Score"
            settingsAnilistRowOrder.setText(currentRowOrder)
            settingsAnilistRowOrder.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, rowOrderMap.keys.toList())
            )
            settingsAnilistRowOrder.setOnItemClickListener { _, _, i, _ ->
                val selectedDisplayOrder = rowOrderMap.keys.toList()[i]
                val selectedApiOrder = rowOrderMap[selectedDisplayOrder] ?: "score"
                lifecycleScope.launch {
                    anilistMutations.updateSettings(rowOrder = selectedApiOrder)
                    Anilist.rowOrder = selectedApiOrder
                    restartApp()
                }
                settingsAnilistRowOrder.clearFocus()
            }

            val containers =
                listOf(binding.animeCustomListsContainer, binding.mangaCustomListsContainer)
            initialAnime = CustomListStore.names(true).toList()
            initialManga = CustomListStore.names(false).toList()
            val customLists = listOf(initialAnime, initialManga)
            val buttons = listOf(binding.addAnimeListButton, binding.addMangaListButton)

            containers.forEachIndexed { index, container ->
                customLists[index].forEach { listName ->
                    addCustomListItem(listName, container, index == 0)
                }
            }

            buttons.forEachIndexed { index, button ->
                button.setOnClickListener {
                    addCustomListItem("", containers[index], index == 0)
                }
            }

            binding.SettingsAnilistCustomListSave.setOnClickListener {
                saveCustomLists()
            }

            val currentTimezone = Anilist.timezone?.let { Anilist.getDisplayTimezone(it, context) }
                ?: context.getString(R.string.selected_no_time_zone)
            settingsAnilistTimezone.setText(currentTimezone)
            settingsAnilistTimezone.setAdapter(
                ArrayAdapter(context, R.layout.item_dropdown, Anilist.timeZone)
            )
            settingsAnilistTimezone.setOnItemClickListener { _, _, i, _ ->
                val selectedTimezone = Anilist.timeZone[i]
                val apiTimezone = Anilist.getApiTimezone(selectedTimezone)
                lifecycleScope.launch {
                    anilistMutations.updateSettings(timezone = apiTimezone)
                    Anilist.timezone = apiTimezone
                    restartApp()
                }
                settingsAnilistTimezone.clearFocus()
            }

            val displayAdultContent = Anilist.adult
            val airingNotifications = Anilist.airingNotifications

            binding.settingsRecyclerView1.adapter = SettingsAdapter(
                arrayListOf(
                    Settings(
                        type = 2,
                        name = getString(R.string.airing_notifications),
                        desc = getString(R.string.airing_notifications_desc),
                        icon = R.drawable.ic_round_notifications_active_24,
                        isChecked = airingNotifications,
                        switch = { isChecked, _ ->
                            lifecycleScope.launch {
                                anilistMutations.updateSettings(airingNotifications = isChecked)
                                Anilist.airingNotifications = isChecked
                                restartApp()
                            }
                        }
                    ),
                    Settings(
                        type = 2,
                        name = getString(R.string.display_adult_content),
                        desc = getString(R.string.display_adult_content_desc),
                        icon = R.drawable.ic_round_nsfw_24,
                        isChecked = displayAdultContent,
                        switch = { isChecked, _ ->
                            lifecycleScope.launch {
                                anilistMutations.updateSettings(displayAdultContent = isChecked)
                                Anilist.adult = isChecked
                                restartApp()
                            }
                        }
                    ),
                )
            )
            binding.settingsRecyclerView1.layoutManager =
                LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)

        }

        binding.settingsRecyclerView2.adapter = SettingsAdapter(
            arrayListOf(
                Settings(
                    type = 2,
                    name = getString(R.string.restrict_messages),
                    desc = getString(R.string.restrict_messages_desc),
                    icon = R.drawable.ic_round_lock_open_24,
                    isChecked = Anilist.restrictMessagesToFollowing,
                    switch = { isChecked, _ ->
                        lifecycleScope.launch {
                            anilistMutations.updateSettings(restrictMessagesToFollowing = isChecked)
                            Anilist.restrictMessagesToFollowing = isChecked
                            restartApp()
                        }
                    }
                ),
            )
        )
        binding.settingsRecyclerView2.layoutManager =
            LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)

    }

    private fun addCustomListItem(listName: String, container: LinearLayout, isAnime: Boolean) {
        val customListItemView = layoutInflater.inflate(R.layout.item_custom_list, container, false)
        val textInputLayout = customListItemView.findViewById<TextInputLayout>(R.id.customListItem)
        val editText = textInputLayout.editText as? TextInputEditText
        editText?.setText(listName)
        customListItemView.tag = listName
        textInputLayout.setEndIconOnClickListener {
            if (writingLists) return@setEndIconOnClickListener
            // Editing the text must never redirect deletion to another saved list.
            val savedName = customListItemView.tag as String
            if (savedName.isEmpty()) {
                container.removeView(customListItemView)
                return@setEndIconOnClickListener
            }
            customAlertDialog().apply {
                setTitle(getString(R.string.delete_custom_list))
                setMessage(getString(R.string.delete_custom_list_confirm, savedName))
                setPosButton(getString(R.string.delete)) {
                    writeLists {
                        if (CustomListStore.delete(isAnime, savedName)) {
                            if (isAnime) initialAnime = initialAnime - savedName
                            else initialManga = initialManga - savedName
                            container.removeView(customListItemView)
                            toast(getString(R.string.list_deleted))
                        } else toast(getString(R.string.list_delete_failed))
                    }
                }
                setNegButton(getString(R.string.cancel))
            }.show()
        }
        container.addView(customListItemView)
    }

    private var initialAnime = emptyList<String>()
    private var initialManga = emptyList<String>()
    private var writingLists = false

    private fun writeLists(block: suspend () -> Unit) {
        if (writingLists) return
        writingLists = true
        binding.SettingsAnilistCustomListSave.isEnabled = false
        lifecycleScope.launch {
            try {
                block()
            } finally {
                writingLists = false
                binding.SettingsAnilistCustomListSave.isEnabled = true
            }
        }
    }

    private fun LinearLayout.editedNames() = children.map {
        it.findViewById<TextInputLayout>(R.id.customListItem).editText?.text.toString().trim()
    }.toList()

    private fun saveCustomLists() {
        val anime = binding.animeCustomListsContainer.editedNames()
        val manga = binding.mangaCustomListsContainer.editedNames()
        if (!CustomListStore.valid(anime) || !CustomListStore.valid(manga)) {
            toast(getString(R.string.invalid_custom_list_names))
            return
        }
        val changedAnime = anime.takeIf { it != initialAnime }
        val changedManga = manga.takeIf { it != initialManga }
        if (changedAnime == null && changedManga == null) return
        writeLists {
            if (CustomListStore.save(initialAnime, changedAnime, initialManga, changedManga)) {
                initialAnime = anime
                initialManga = manga
                binding.animeCustomListsContainer.children.zip(anime.asSequence()).forEach { (view, name) -> view.tag = name }
                binding.mangaCustomListsContainer.children.zip(manga.asSequence()).forEach { (view, name) -> view.tag = name }
                toast(getString(R.string.custom_list_saved))
            } else toast(getString(R.string.custom_list_save_failed))
        }
    }
}
