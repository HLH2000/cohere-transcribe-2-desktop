package com.cohere.transcribe.translator.ui

import androidx.compose.runtime.compositionLocalOf
import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.ResolvedUiLanguage

val LocalUiLanguage = compositionLocalOf { ResolvedUiLanguage.ZH_TW }
val LocalStrings = compositionLocalOf { AppStrings.forLanguage(ResolvedUiLanguage.ZH_TW) }
