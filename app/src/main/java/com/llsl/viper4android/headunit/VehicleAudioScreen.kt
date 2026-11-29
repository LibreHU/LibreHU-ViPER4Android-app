package com.llsl.viper4android.headunit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.llsl.viper4android.R
import com.llsl.viper4android.ui.components.LabeledSlider
import com.llsl.viper4android.ui.components.LabeledSwitch
import com.llsl.viper4android.ui.components.UiDimens
import com.llsl.viper4android.ui.screens.main.EffectSection
import kotlin.math.roundToInt

private const val TONE_MAX = 20
private const val FADER_MAX = 60
private const val FADER_CENTER = 30
private const val LOUDNESS_MAX = 15
private const val SUB_MAX = 12
private const val ANDROID_GAIN_MAX = 8

// LibreHU-service API 10 ranges.
private const val TONE_DB = 20
private const val LOUDNESS_DB = 20
private const val ANDROID_GAIN_DB = 20
private const val TRIM_MIN = -20
private const val TRIM_MAX = 6

// ROHM BD37534 choices (datasheet), Q given x100.
private val BASS_FREQS = listOf(60, 80, 100, 120)
private val BASS_QS = listOf(50, 100, 150, 200)
private val MIDDLE_FREQS = listOf(500, 1000, 1500, 2500)
private val MIDDLE_QS = listOf(75, 100, 125, 150)
private val TREBLE_FREQS = listOf(7500, 10000, 12500, 15000)
private val TREBLE_QS = listOf(75, 125)
private val LOUDNESS_FREQS = listOf(250, 400, 800)
private val SUB_CUTOFFS = listOf(55, 85, 120, 160, 0)

/**
 * Settings of the head unit audio processor (after Android's mixer) through LibreHU-service: volume, fader,
 * balance, tone, loudness, subwoofer and the external amplifier remote output.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleAudioScreen(
    onBack: () -> Unit,
    viewModel: VehicleAudioViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.vehicle_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.vehicle_back))
                    }
                },
                actions = {
                    if (state.connected) {
                        IconButton(onClick = viewModel::reload) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.vehicle_reload))
                        }
                        IconButton(onClick = viewModel::resetToDefaults) {
                            Icon(Icons.Default.SettingsBackupRestore, contentDescription = stringResource(R.string.vehicle_reset))
                        }
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
            )
        },
    ) { padding ->
        when {
            !state.supported -> StatusCard(stringResource(R.string.vehicle_not_supported), Modifier.padding(padding))
            !state.connected -> StatusCard(stringResource(R.string.vehicle_connecting), Modifier.padding(padding))
            else -> VehicleAudioContent(state, viewModel, Modifier.padding(padding))
        }
    }
}

@Composable
private fun StatusCard(
    text: String,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth().padding(UiDimens.Medium)) {
        Text(text = text, modifier = Modifier.padding(UiDimens.Medium), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun VehicleAudioContent(
    state: VehicleAudioState,
    viewModel: VehicleAudioViewModel,
    modifier: Modifier = Modifier,
) {
    val a = state.audio
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = UiDimens.Medium),
    ) {
        if (state.status.isNotEmpty() && !state.running) {
            item { StatusCard(stringResource(R.string.vehicle_not_running, state.status)) }
        } else if (state.running && !state.acc) {
            item { StatusCard(stringResource(R.string.vehicle_acc_off)) }
        }
        state.board?.let { b ->
            item {
                StatusCard(
                    if (b.supported) {
                        stringResource(R.string.vehicle_board, b.boardId.ifEmpty { "?" }, b.chip.ifEmpty { "?" })
                    } else {
                        stringResource(R.string.vehicle_chip_not_supported, b.chip.ifEmpty { "?" }, b.boardId.ifEmpty { "?" })
                    },
                )
            }
        }
        item { Spacer(modifier = Modifier.height(UiDimens.Medium)) }

        item {
            Section(R.string.section_vehicle_volume, R.string.desc_vehicle_volume, Icons.AutoMirrored.Filled.VolumeUp) {
                val top = if (state.api10) a.volumeLimit else a.maxVolume
                IntSlider(stringResource(R.string.label_vehicle_volume), a.volume, top) { viewModel.setVolume(it) }
                LabeledSwitch(
                    label = stringResource(R.string.label_vehicle_mute),
                    checked = a.muted,
                    onCheckedChange = viewModel::setMuted,
                )
                if (state.api10) {
                    // Highest step the controls reach (below the amplifier's clipping point, for instance).
                    RangeSlider(stringResource(R.string.label_vehicle_volume_limit), a.volumeLimit, 1, a.maxVolume, { "$it" }) {
                        viewModel.setVolumeLimit(it)
                    }
                }
            }
        }

        item { FaderBalanceSection(a, viewModel, state.api10) }

        if (state.api10) {
            item { ToneSection(a, viewModel) }
            item { SubwooferSection(a, viewModel) }
        } else {
            item { LegacyToneSection(a, viewModel) }
            item { LegacySubwooferSection(a, viewModel) }
        }

        // LibreHU-service API 9: gain of the Android input, before the volume (BD37534 boards only)
        if (state.api9 && state.board?.supported != false) {
            item {
                Section(R.string.section_vehicle_android_gain, R.string.desc_vehicle_android_gain, Icons.Default.Tune) {
                    val max = if (state.api10) ANDROID_GAIN_DB else ANDROID_GAIN_MAX
                    IntSlider(stringResource(R.string.label_vehicle_android_gain), a.androidGain, max, label = { "+$it dB" }) {
                        viewModel.setAndroidGain(it)
                    }
                    Text(
                        text = stringResource(R.string.vehicle_android_gain_jancar, state.board?.jancarAndroidGain ?: 4),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Section(R.string.section_vehicle_ext_amp, R.string.desc_vehicle_ext_amp, Icons.Default.PowerSettingsNew) {
                LabeledSwitch(
                    label = stringResource(R.string.label_vehicle_ext_amp),
                    checked = a.externalAmp,
                    onCheckedChange = viewModel::setExternalAmp,
                )
            }
        }
    }
}

/** Tone of LibreHU-service API 10: 1 dB steps, BD37534 band frequencies / Q and loudness details. */
@Composable
private fun ToneSection(
    a: HuAudio,
    viewModel: VehicleAudioViewModel,
) {
    val bd = a.driver == "BD37534"
    Section(R.string.section_vehicle_tone, R.string.desc_vehicle_tone_db, Icons.Default.GraphicEq) {
        // Off: the chip's tone and loudness stay flat, the equaliser is ViPER's (no double correction).
        LabeledSwitch(
            label = stringResource(R.string.label_vehicle_tone_by_viper),
            checked = a.toneByViper,
            onCheckedChange = viewModel::setToneByViper,
            subtitle = stringResource(R.string.desc_vehicle_tone_by_viper),
        )
        if (!a.toneByViper) {
            RangeSlider(stringResource(R.string.label_vehicle_bass), a.bassDb, -TONE_DB, TONE_DB, ::db) {
                viewModel.setToneDb(it, a.middleDb, a.trebleDb)
            }
            if (bd) BandChoices(a.bassFreq, BASS_FREQS, a.bassQ, BASS_QS, "bassFreq", "bassQ", viewModel)
            RangeSlider(stringResource(R.string.label_vehicle_middle), a.middleDb, -TONE_DB, TONE_DB, ::db) {
                viewModel.setToneDb(a.bassDb, it, a.trebleDb)
            }
            if (bd) BandChoices(a.middleFreq, MIDDLE_FREQS, a.middleQ, MIDDLE_QS, "middleFreq", "middleQ", viewModel)
            RangeSlider(stringResource(R.string.label_vehicle_treble), a.trebleDb, -TONE_DB, TONE_DB, ::db) {
                viewModel.setToneDb(a.bassDb, a.middleDb, it)
            }
            if (bd) BandChoices(a.trebleFreq, TREBLE_FREQS, a.trebleQ, TREBLE_QS, "trebleFreq", "trebleQ", viewModel)
            RangeSlider(stringResource(R.string.label_vehicle_loudness), a.loudness, 0, LOUDNESS_DB, { "$it dB" }) {
                viewModel.setLoudness(it)
            }
            if (bd) {
                ChoiceSlider(stringResource(R.string.label_vehicle_loudness_freq), LOUDNESS_FREQS.map { it to hz(it) }, a.loudnessFreq) {
                    viewModel.setLoudnessFreq(it)
                }
                ChoiceSlider(stringResource(R.string.label_vehicle_loudness_hicut), (1..4).map { it to "$it" }, a.loudnessHicut) {
                    viewModel.setLoudnessHicut(it)
                }
            }
        }
    }
}

@Composable
private fun BandChoices(
    freq: Int,
    freqs: List<Int>,
    q: Int,
    qs: List<Int>,
    freqKey: String,
    qKey: String,
    viewModel: VehicleAudioViewModel,
) {
    ChoiceSlider(stringResource(R.string.label_vehicle_band_freq), freqs.map { it to hz(it) }, freq) { viewModel.setBand(freqKey, it) }
    ChoiceSlider(stringResource(R.string.label_vehicle_band_q), qs.map { it to "%.2f".format(it / 100.0) }, q) {
        viewModel.setBand(qKey, it)
    }
}

/** Subwoofer of LibreHU-service API 10: level from the board's base, BD37534 low-pass, phase and output. */
@Composable
private fun SubwooferSection(
    a: HuAudio,
    viewModel: VehicleAudioViewModel,
) {
    Section(R.string.section_vehicle_subwoofer, R.string.desc_vehicle_subwoofer, Icons.Default.SurroundSound) {
        LabeledSwitch(
            label = stringResource(R.string.label_vehicle_sub_switch),
            checked = a.subwoofer,
            onCheckedChange = { viewModel.setSubwoofer(it, a.subLevel) },
        )
        // dB = the board's base (Jancar's: A0 -10, A1 -5) + level.
        RangeSlider(stringResource(R.string.label_vehicle_subwoofer), a.subLevel, 0, a.subMaxLevel, { db(it + a.subBaseDb) }) {
            viewModel.setSubwoofer(a.subwoofer, it)
        }
        if (a.driver == "BD37534" && a.subwoofer) {
            val off = stringResource(R.string.vehicle_filter_off)
            val cutoffs = SUB_CUTOFFS.map { it to if (it == 0) off else hz(it) }
            ChoiceSlider(stringResource(R.string.label_vehicle_sub_cutoff), cutoffs, a.subCutoff) { viewModel.setSubCutoff(it) }
            LabeledSwitch(
                label = stringResource(R.string.label_vehicle_sub_phase),
                checked = a.subPhase180,
                onCheckedChange = viewModel::setSubPhase,
            )
            ChoiceSlider(
                stringResource(R.string.label_vehicle_sub_output),
                listOf(
                    0 to stringResource(R.string.vehicle_sub_output_lpf),
                    1 to stringResource(R.string.vehicle_sub_output_front),
                    2 to stringResource(R.string.vehicle_sub_output_rear),
                ),
                a.subOutput,
            ) { viewModel.setSubOutput(it) }
        }
    }
}

/** Tone of LibreHU-service before API 10: 2 dB steps. */
@Composable
private fun LegacyToneSection(
    a: HuAudio,
    viewModel: VehicleAudioViewModel,
) {
    Section(R.string.section_vehicle_tone, R.string.desc_vehicle_tone, Icons.Default.GraphicEq) {
        IntSlider(stringResource(R.string.label_vehicle_bass), a.bass, TONE_MAX, centered = true) {
            viewModel.setTone(it, a.middle, a.treble)
        }
        IntSlider(stringResource(R.string.label_vehicle_middle), a.middle, TONE_MAX, centered = true) {
            viewModel.setTone(a.bass, it, a.treble)
        }
        IntSlider(stringResource(R.string.label_vehicle_treble), a.treble, TONE_MAX, centered = true) {
            viewModel.setTone(a.bass, a.middle, it)
        }
    }
}

/** Loudness and subwoofer of LibreHU-service before API 10 (level 0..12 = -5..+7 dB). */
@Composable
private fun LegacySubwooferSection(
    a: HuAudio,
    viewModel: VehicleAudioViewModel,
) {
    Section(R.string.section_vehicle_sub, R.string.desc_vehicle_sub, Icons.Default.SurroundSound) {
        IntSlider(stringResource(R.string.label_vehicle_loudness), a.loudness, LOUDNESS_MAX) { viewModel.setLoudness(it) }
        LabeledSwitch(
            label = stringResource(R.string.label_vehicle_sub_switch),
            checked = a.subwoofer,
            onCheckedChange = { viewModel.setSubwoofer(it, a.subLevel) },
        )
        IntSlider(stringResource(R.string.label_vehicle_subwoofer), a.subLevel, SUB_MAX, label = { signed(it - 5) + " dB" }) {
            viewModel.setSubwoofer(a.subwoofer, it)
        }
    }
}

@Composable
private fun Section(
    title: Int,
    description: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    EffectSection(
        title = stringResource(title),
        enabled = true,
        onEnabledChange = {},
        descriptionRes = description,
        icon = icon,
        hasEnableSwitch = false,
        initiallyExpanded = true,
    ) {
        content()
    }
}

@Composable
private fun FaderBalanceSection(
    a: HuAudio,
    viewModel: VehicleAudioViewModel,
    api10: Boolean,
) {
    Section(R.string.section_vehicle_fader, R.string.desc_vehicle_fader, Icons.Default.SpeakerGroup) {
        Column(verticalArrangement = Arrangement.spacedBy(UiDimens.Small)) {
            IntSlider(stringResource(R.string.label_vehicle_balance), a.balance, FADER_MAX, label = {
                sideLabel(it - FADER_CENTER, "L", "R")
            }) { viewModel.setBalanceFade(it, a.fade) }
            // Fade 0 = front, 60 = rear (ivi-services convention, kept by LibreHU-service).
            IntSlider(stringResource(R.string.label_vehicle_fade), a.fade, FADER_MAX, label = {
                sideLabel(it - FADER_CENTER, "F", "R")
            }) { viewModel.setBalanceFade(a.balance, it) }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { viewModel.setBalanceFade(FADER_CENTER, FADER_CENTER) }) {
                    Icon(Icons.Default.SettingsBackupRestore, contentDescription = stringResource(R.string.vehicle_center))
                }
            }
            if (api10) {
                // Own level of each speaker on top of balance / fader (API 10).
                Text(
                    text = stringResource(R.string.vehicle_trims_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val names =
                    listOf(
                        R.string.label_vehicle_trim_fl,
                        R.string.label_vehicle_trim_fr,
                        R.string.label_vehicle_trim_rl,
                        R.string.label_vehicle_trim_rr,
                    )
                for (i in names.indices) {
                    RangeSlider(stringResource(names[i]), a.trims.getOrElse(i) { 0 }, TRIM_MIN, TRIM_MAX, ::db) { viewModel.setTrim(i, it) }
                }
            }
        }
    }
}

@Composable
private fun IntSlider(
    title: String,
    value: Int,
    max: Int,
    centered: Boolean = false,
    label: (Int) -> String = { if (centered) signed(it - max / 2) else it.toString() },
    onChange: (Int) -> Unit,
) {
    LabeledSlider(
        label = title,
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = 0f..max.toFloat(),
        steps = (max - 1).coerceAtLeast(0),
        valueLabel = label(value),
    )
}

private fun signed(v: Int): String = if (v > 0) "+$v" else v.toString()

/** Offset from center as "L3" / "C" / "R5" (or F/R for the fader). */
private fun sideLabel(
    offset: Int,
    negative: String,
    positive: String,
): String =
    when {
        offset < 0 -> "$negative${-offset}"
        offset > 0 -> "$positive$offset"
        else -> "C"
    }

/** Slider over [min]..[max] with its own label. */
@Composable
private fun RangeSlider(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    label: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    LabeledSlider(
        label = title,
        value = value.coerceIn(min, max).toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = min.toFloat()..max.toFloat(),
        steps = (max - min - 1).coerceAtLeast(0),
        valueLabel = label(value),
    )
}

/** Slider over a list of choices (value, label). */
@Composable
private fun ChoiceSlider(
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    onChange: (Int) -> Unit,
) {
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    LabeledSlider(
        label = title,
        value = index.toFloat(),
        onValueChange = { v ->
            val i = v.roundToInt().coerceIn(0, options.lastIndex)
            if (i != index) onChange(options[i].first)
        },
        valueRange = 0f..options.lastIndex.toFloat(),
        steps = (options.size - 2).coerceAtLeast(0),
        valueLabel = options[index].second,
    )
}

private fun db(v: Int): String = signed(v) + " dB"

private fun hz(v: Int): String = if (v >= 1000) "%.1f kHz".format(v / 1000.0).replace(".0 kHz", " kHz") else "$v Hz"
