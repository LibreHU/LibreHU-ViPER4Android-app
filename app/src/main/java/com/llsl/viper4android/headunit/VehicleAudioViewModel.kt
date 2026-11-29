package com.llsl.viper4android.headunit

import android.app.Application
import android.os.Bundle
import android.os.RemoteException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.librehu.service.ILibreHuCallback
import org.librehu.service.ILibreHuService
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** Settings of the audio processor as reported by LibreHU-service. */
data class HuAudio(
    val volume: Int = 0,
    val maxVolume: Int = 40,
    val muted: Boolean = false,
    val bass: Int = 10,
    val middle: Int = 10,
    val treble: Int = 10,
    val balance: Int = 30,
    val fade: Int = 30,
    val loudness: Int = 0,
    val subwoofer: Boolean = false,
    val subLevel: Int = 6,
    val externalAmp: Boolean = false,
    /** Gain of the sound processor's Android input, dB (LibreHU-service API 9). */
    val androidGain: Int = 0,
    // LibreHU-service API 10 (getAudioAdvanced): every setting of the sound processor.
    /** Tone gains in 1 dB steps (-20..+20). */
    val bassDb: Int = 0,
    val middleDb: Int = 0,
    val trebleDb: Int = 0,
    /** BD37534 centre frequencies (Hz) and Q (x100) of the three bands. */
    val bassFreq: Int = 80,
    val bassQ: Int = 100,
    val middleFreq: Int = 1500,
    val middleQ: Int = 100,
    val trebleFreq: Int = 12500,
    val trebleQ: Int = 75,
    /** BD37534 loudness centre frequency (Hz) and high cut (1..4). */
    val loudnessFreq: Int = 800,
    val loudnessHicut: Int = 1,
    /** Subwoofer low-pass (Hz, 0 = off), phase and output (0 low-pass, 1 front copy, 2 rear copy), BD37534. */
    val subCutoff: Int = 120,
    val subPhase180: Boolean = false,
    val subOutput: Int = 0,
    /** dB of subwoofer step 0 (the board's base, as Jancar) and the highest step. */
    val subBaseDb: Int = -5,
    val subMaxLevel: Int = 12,
    /** Own level of FL, FR, RL, RR on top of balance / fader, dB (-20..+6). */
    val trims: List<Int> = listOf(0, 0, 0, 0),
    /** Highest volume step the controls reach. */
    val volumeLimit: Int = 40,
    /** The chip's tone and loudness held flat: the equaliser is ViPER's. */
    val toneByViper: Boolean = false,
    /** Driver LibreHU-service runs ("BD37534", "BU32107", "AK7604", empty). */
    val driver: String = "",
)

/** Board of the head unit as LibreHU-service detects it (API 9, kernel board id). */
data class HuBoard(
    val boardId: String = "",
    val chip: String = "",
    /** False when LibreHU-service does not drive this board's sound processor yet. */
    val supported: Boolean = true,
    /** Gain Jancar's firmware sets on the Android input of this board, dB. */
    val jancarAndroidGain: Int = 4,
)

data class VehicleAudioState(
    val supported: Boolean = false,
    val connected: Boolean = false,
    val status: String = "",
    val running: Boolean = false,
    val acc: Boolean = false,
    val audio: HuAudio = HuAudio(),
    /** LibreHU-service API 9 or later: Android input gain and board info available. */
    val api9: Boolean = false,
    /** LibreHU-service API 10 or later: every setting of the sound processor (getAudioAdvanced). */
    val api10: Boolean = false,
    val board: HuBoard? = null,
)

@HiltViewModel
class VehicleAudioViewModel
    @Inject
    constructor(
        application: Application,
    ) : AndroidViewModel(application) {
        private val client = LibreHuClient(application)

        private val _state = MutableStateFlow(VehicleAudioState(supported = LibreHuClient.isSupported(application)))
        val state: StateFlow<VehicleAudioState> = _state.asStateFlow()

        // Slider moves are coalesced: only the latest call per setting is sent to the service.
        private val pending = ConcurrentHashMap<String, (ILibreHuService) -> Unit>()
        private val wakeUp = Channel<Unit>(Channel.CONFLATED)

        @Volatile
        private var lastLocalChange = 0L

        private val callback =
            object : ILibreHuCallback.Stub() {
                override fun onVehicleFlags(flags: Int) = reload()

                // Ignore the echo of our own changes while the user drags a slider.
                override fun onAudioChanged() {
                    if (pending.isEmpty() && System.currentTimeMillis() - lastLocalChange > ECHO_WINDOW_MS) reload()
                }

                override fun onMcuFrame(
                    cmd: Int,
                    data: ByteArray?,
                    fromMcu: Boolean,
                ) {}

                override fun onKey(
                    channel: Int,
                    values: IntArray?,
                    released: Boolean,
                    learning: Boolean,
                ) {}

                override fun onCanData(data: ByteArray?) {}
            }

        init {
            if (_state.value.supported) {
                viewModelScope.launch {
                    client.service.collect { s ->
                        _state.update { it.copy(connected = s != null) }
                        if (s != null) {
                            remote { it.registerCallback(callback) }
                            reload()
                        }
                    }
                }
                viewModelScope.launch(Dispatchers.IO) {
                    for (signal in wakeUp) {
                        val s = client.service.value ?: continue
                        for (key in pending.keys.toList()) {
                            val op = pending.remove(key) ?: continue
                            try {
                                op(s)
                            } catch (_: RemoteException) {
                            } catch (_: SecurityException) {
                                // refused by LibreHU-service (its Access page): no head unit settings, no crash
                            }
                        }
                        delay(SEND_INTERVAL_MS)
                    }
                }
                client.bind()
            }
        }

        fun reload() {
            viewModelScope.launch(Dispatchers.IO) {
                val s = client.service.value ?: return@launch
                try {
                    val tone = s.tone
                    val bf = s.balanceFade
                    val flags = s.vehicleFlags
                    val status = s.status
                    val api = s.apiVersion
                    val api9 = api >= 9
                    val api10 = api >= 10
                    val info = if (api9) s.boardInfo else null
                    val adv = if (api10) s.audioAdvanced else null
                    val board =
                        info?.let {
                            HuBoard(
                                boardId = it.getString("boardId").orEmpty(),
                                chip = it.getString("chip").orEmpty(),
                                supported = it.getBoolean("supported", true),
                                jancarAndroidGain = it.getInt("jancarAndroidGain", 4),
                            )
                        }
                    val audio =
                        HuAudio(
                            volume = s.volume,
                            maxVolume = s.maxVolume,
                            muted = s.isMuted,
                            bass = tone[0],
                            middle = tone[1],
                            treble = tone[2],
                            balance = bf[0],
                            fade = bf[1],
                            loudness = s.loudness,
                            subwoofer = s.isSubwooferOn,
                            subLevel = s.subwooferLevel,
                            externalAmp = s.isExternalAmpEnabled,
                            androidGain = if (api9) s.androidInputGain else 0,
                        ).withAdvanced(adv, tone)
                    _state.update {
                        it.copy(
                            status = status,
                            running = status.startsWith("RUNNING"),
                            acc = flags and LibreHuClient.FLAG_ACC != 0,
                            audio = audio,
                            api9 = api9,
                            api10 = api10,
                            board = board,
                        )
                    }
                } catch (_: RemoteException) {
                } catch (_: SecurityException) {
                    // refused by LibreHU-service (its Access page): no head unit settings, no crash
                }
            }
        }

        /** Applies [change] to the displayed state now and sends [op] (coalesced under [key]) to the service. */
        private fun edit(
            key: String,
            change: (HuAudio) -> HuAudio,
            op: (ILibreHuService) -> Unit,
        ) {
            lastLocalChange = System.currentTimeMillis()
            _state.update { it.copy(audio = change(it.audio)) }
            pending[key] = op
            wakeUp.trySend(Unit)
        }

        fun setVolume(v: Int) = edit("volume", { it.copy(volume = v) }) { it.setVolume(v) }

        fun setMuted(m: Boolean) = edit("mute", { it.copy(muted = m) }) { it.setMuted(m) }

        fun setTone(
            bass: Int,
            middle: Int,
            treble: Int,
        ) = edit("tone", { it.copy(bass = bass, middle = middle, treble = treble) }) { it.setTone(bass, middle, treble) }

        fun setBalanceFade(
            balance: Int,
            fade: Int,
        ) = edit("bf", { it.copy(balance = balance, fade = fade) }) { it.setBalanceFade(balance, fade) }

        fun setLoudness(v: Int) = edit("loudness", { it.copy(loudness = v) }) { it.setLoudness(v) }

        fun setSubwoofer(
            on: Boolean,
            level: Int,
        ) = edit("sub", { it.copy(subwoofer = on, subLevel = level) }) { it.setSubwoofer(on, level) }

        fun setAndroidGain(db: Int) = edit("gain", { it.copy(androidGain = db) }) { it.setAndroidInputGain(db) }

        fun setExternalAmp(on: Boolean) = edit("amp", { it.copy(externalAmp = on) }) { it.setExternalAmpEnabled(on) }

        /** One setting of getAudioAdvanced (API 10), sent alone. */
        private fun advanced(
            key: String,
            change: (HuAudio) -> HuAudio,
            fill: Bundle.() -> Unit,
        ) = edit("adv:$key", change) { it.setAudioAdvanced(Bundle().apply(fill)) }

        fun setToneDb(
            bass: Int,
            middle: Int,
            treble: Int,
        ) = advanced("tone", { it.copy(bassDb = bass, middleDb = middle, trebleDb = treble) }) {
            putInt("bassDb", bass)
            putInt("middleDb", middle)
            putInt("trebleDb", treble)
        }

        /** Centre frequency or Q of a band: [key] is one of bassFreq, bassQ, middleFreq, middleQ, trebleFreq, trebleQ. */
        fun setBand(
            key: String,
            value: Int,
        ) = advanced(key, { it.band(key, value) }) { putInt(key, value) }

        fun setLoudnessFreq(hz: Int) = advanced("loudnessFreq", { it.copy(loudnessFreq = hz) }) { putInt("loudnessFreq", hz) }

        fun setLoudnessHicut(v: Int) = advanced("loudnessHicut", { it.copy(loudnessHicut = v) }) { putInt("loudnessHicut", v) }

        fun setSubCutoff(hz: Int) = advanced("subCutoff", { it.copy(subCutoff = hz) }) { putInt("subCutoff", hz) }

        fun setSubPhase(invert: Boolean) = advanced("subPhase180", { it.copy(subPhase180 = invert) }) { putBoolean("subPhase180", invert) }

        fun setSubOutput(v: Int) = advanced("subOutput", { it.copy(subOutput = v) }) { putInt("subOutput", v) }

        fun setTrim(
            speaker: Int,
            db: Int,
        ) {
            val trims = _state.value.audio.trims.toMutableList().also { it[speaker] = db }
            advanced("trims", { it.copy(trims = trims) }) { putIntArray("trims", trims.toIntArray()) }
        }

        fun setVolumeLimit(v: Int) =
            advanced("maxVolume", { it.copy(volumeLimit = v, volume = minOf(it.volume, v)) }) { putInt("maxVolume", v) }

        fun setToneByViper(on: Boolean) = advanced("toneByViper", { it.copy(toneByViper = on) }) { putBoolean("toneByViper", on) }

        fun resetToDefaults() {
            val d = HuAudio()
            setTone(d.bass, d.middle, d.treble)
            setBalanceFade(d.balance, d.fade)
            setLoudness(d.loudness)
            if (_state.value.api10) for (i in 0 until 4) setTrim(i, 0)
        }

        private inline fun remote(block: (ILibreHuService) -> Unit) {
            val s = client.service.value ?: return
            try {
                block(s)
            } catch (_: RemoteException) {
            } catch (_: SecurityException) {
                // refused by LibreHU-service (its Access page): no head unit settings, no crash
            }
        }

        override fun onCleared() {
            remote { it.unregisterCallback(callback) }
            client.unbind()
            wakeUp.close()
            super.onCleared()
        }

        private companion object {
            const val ECHO_WINDOW_MS = 1000L
            const val SEND_INTERVAL_MS = 30L
        }
    }

/** Reads the API 10 Bundle; without it, the 1 dB gains come from the 2 dB steps of getTone. */
private fun HuAudio.withAdvanced(
    adv: Bundle?,
    tone: IntArray,
): HuAudio {
    if (adv == null) return copy(bassDb = 2 * tone[0] - 20, middleDb = 2 * tone[1] - 20, trebleDb = 2 * tone[2] - 20)
    return copy(
        bassDb = adv.getInt("bassDb"),
        middleDb = adv.getInt("middleDb"),
        trebleDb = adv.getInt("trebleDb"),
        bassFreq = adv.getInt("bassFreq", bassFreq),
        bassQ = adv.getInt("bassQ", bassQ),
        middleFreq = adv.getInt("middleFreq", middleFreq),
        middleQ = adv.getInt("middleQ", middleQ),
        trebleFreq = adv.getInt("trebleFreq", trebleFreq),
        trebleQ = adv.getInt("trebleQ", trebleQ),
        loudnessFreq = adv.getInt("loudnessFreq", loudnessFreq),
        loudnessHicut = adv.getInt("loudnessHicut", loudnessHicut),
        subCutoff = adv.getInt("subCutoff", subCutoff),
        subPhase180 = adv.getBoolean("subPhase180"),
        subOutput = adv.getInt("subOutput"),
        subBaseDb = adv.getInt("subBaseDb", -5),
        subMaxLevel = adv.getInt("subMaxLevel", 12),
        trims = adv.getIntArray("trims")?.toList() ?: trims,
        volumeLimit = adv.getInt("maxVolume", maxVolume),
        toneByViper = adv.getBoolean("toneByViper"),
        driver = adv.getString("driver").orEmpty(),
    )
}

private fun HuAudio.band(
    key: String,
    value: Int,
): HuAudio =
    when (key) {
        "bassFreq" -> copy(bassFreq = value)
        "bassQ" -> copy(bassQ = value)
        "middleFreq" -> copy(middleFreq = value)
        "middleQ" -> copy(middleQ = value)
        "trebleFreq" -> copy(trebleFreq = value)
        "trebleQ" -> copy(trebleQ = value)
        else -> this
    }
