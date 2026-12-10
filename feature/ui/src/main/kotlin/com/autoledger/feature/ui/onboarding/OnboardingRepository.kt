package com.autoledger.feature.ui.onboarding

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AppSection(val prefKey: String) {
    LEDGER("seen_section_ledger"),
    DRAFT_BOX("seen_section_draftbox"),
    PERSONALIZATION("seen_section_personalization"),
    SETTINGS("seen_section_settings"),
}

data class OnboardingState(
    val welcomeCompleted: Boolean = false,
    val seenSections: Set<AppSection> = emptySet(),
)

@Singleton
class OnboardingRepository @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    fun completeWelcome() {
        prefs.edit().putBoolean(KEY_WELCOME_COMPLETED, true).apply()
        _state.value = _state.value.copy(welcomeCompleted = true)
    }

    fun markSectionSeen(section: AppSection) {
        if (section in _state.value.seenSections) return
        prefs.edit().putBoolean(section.prefKey, true).apply()
        _state.value = _state.value.copy(seenSections = _state.value.seenSections + section)
    }

    fun resetAllGuides() {
        prefs.edit().clear().apply()
        _state.value = OnboardingState(welcomeCompleted = false, seenSections = emptySet())
    }

    private fun load(): OnboardingState {
        val welcome = prefs.getBoolean(KEY_WELCOME_COMPLETED, false)
        val seen = AppSection.entries.filter { prefs.getBoolean(it.prefKey, false) }.toSet()
        return OnboardingState(welcomeCompleted = welcome, seenSections = seen)
    }

    companion object {
        private const val PREFS_NAME = "autoledger_onboarding_prefs"
        private const val KEY_WELCOME_COMPLETED = "welcome_completed"
    }
}
