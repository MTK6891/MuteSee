package com.mutesee.feature.search

import androidx.annotation.StringRes
import com.mutesee.R
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.custom.CustomSourceRegistry

/** Short platform label shown on tabs, badges and player screens. */
@StringRes
fun sourceShortNameRes(id: String): Int? = when (id) {
    "kw" -> R.string.source_kw
    "kg" -> R.string.source_kg
    "wy" -> R.string.source_wy
    "tx" -> R.string.source_tx
    "qs" -> R.string.source_qs
    "mg" -> R.string.source_mg
    "bili" -> R.string.source_bili
    else -> null
}

/** Short quality chip label for a source level. */
@StringRes
fun levelLabelRes(level: String): Int? = when (level) {
    "standard" -> R.string.level_standard
    "exhigh" -> R.string.level_exhigh
    "lossless" -> R.string.level_lossless
    "hires" -> R.string.level_hires
    "atmos" -> R.string.level_atmos
    "atmos_plus" -> R.string.level_atmos_plus
    "master" -> R.string.level_master
    "sky" -> R.string.level_sky
    "jyeffect" -> R.string.level_jyeffect
    "jymaster" -> R.string.level_jymaster
    "sur" -> R.string.level_sur
    "clear" -> R.string.level_clear
    "bili192" -> R.string.level_bili192
    else -> null
}

/** Plain quality name used when the level is unknown. */
fun levelFallbackName(level: String): String =
    SourceConfig.LEVEL_LABELS[level] ?: CustomSourceRegistry.levelName(level) ?: level
