package io.github.ahanafy41.waraqa.ui.settings

import io.github.ahanafy41.waraqa.domain.ModelDescriptor
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.models.ModelManifest

const val FULL_PRESET_NOTICE_AR = "تم تفعيل الوضع التراثي الكامل بأعلى دقة."
private const val FAST_INT8_NOTICE_AR = "تم تفعيل وضع القراءة السريعة باستخدام النموذج الأخف v1-int8."
private const val FAST_NO_LAYOUT_NOTICE_AR = "تم تفعيل وضع القراءة السريعة بدون تحليل التخطيط."
private const val BALANCED_INT8_NOTICE_AR = "تم تفعيل الوضع المتوازن (تخطيط تراثي + v1-int8 السريع)."
private const val BALANCED_FP16_NOTICE_AR = "تم تفعيل الوضع المتوازن باستخدام النموذج المتاح v1."

fun hasInstalledInt8Model(models: List<ModelDescriptor>, installedIds: Set<String>): Boolean =
    models.any { it.localFileName == ModelManifest.INT8_FILE && it.id in installedIds }

fun applyFastReadingPreset(config: OcrConfig, hasInt8Model: Boolean): OcrConfig =
    config.copy(
        recognizerFile = if (hasInt8Model) ModelManifest.INT8_FILE else ModelManifest.FP16_FILE,
        useLayout = false,
        useTables = false,
        useCouplets = false,
    )

fun applyBalancedPreset(config: OcrConfig, hasInt8Model: Boolean): OcrConfig =
    config.copy(
        recognizerFile = if (hasInt8Model) ModelManifest.INT8_FILE else ModelManifest.FP16_FILE,
        useLayout = true,
        useTables = true,
        useCouplets = true,
    )

fun applyFullTurathPreset(config: OcrConfig): OcrConfig =
    config.copy(
        recognizerFile = ModelManifest.FP16_FILE,
        useLayout = true,
        useTables = true,
        useCouplets = true,
    )

fun fastPresetNoticeAr(hasInt8Model: Boolean): String =
    if (hasInt8Model) FAST_INT8_NOTICE_AR else FAST_NO_LAYOUT_NOTICE_AR

fun balancedPresetNoticeAr(hasInt8Model: Boolean): String =
    if (hasInt8Model) BALANCED_INT8_NOTICE_AR else BALANCED_FP16_NOTICE_AR
