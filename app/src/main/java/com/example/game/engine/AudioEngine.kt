package com.example.game.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Low-latency real-time PCM audio synthesizer mirroring the original Web Audio recipe:
 * - Triple oscillator engine (sawtooth 1.0x, square 0.5x, sawtooth 1.51x) through speed-swept lowpass
 * - High-pass wind & nitro hiss
 * - Crash explosion boom + layered metal crunch / shattering glass bursts
 * - Near-miss whoosh chime
 */
class AudioEngine {
    private val sampleRate = 22050
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    @Volatile private var muted = false
    @Volatile private var playing = false
    @Volatile private var targetSpeed = 0f
    @Volatile private var targetNitro = false
    @Volatile private var targetBrake = false

    @Volatile private var crashTriggerSeq = 0
    @Volatile private var nearMissTriggerSeq = 0

    fun start() {
        if (running.getAndSet(true)) return
        thread = Thread({ runLoop() }, "HighwayAudioSynth").apply {
            priority = Thread.NORM_PRIORITY + 1
            isDaemon = true
            start()
        }
    }

    fun release() {
        running.set(false)
        thread?.join(200)
        thread = null
    }

    fun setMuted(value: Boolean) {
        muted = value
    }

    fun setPlaying(value: Boolean) {
        playing = value
    }

    fun updateTelemetry(speed: Float, nitro: Boolean, brake: Boolean) {
        targetSpeed = speed
        targetNitro = nitro
        targetBrake = brake
    }

    fun triggerCrash() {
        playing = false
        crashTriggerSeq++
    }

    fun triggerNearMiss() {
        nearMissTriggerSeq++
    }

    private fun runLoop() {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val chunkSamples = 512
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minBufBytes, chunkSamples * 4))
                .build()
        } catch (_: Exception) {
            running.set(false)
            return
        }

        val pcm = ShortArray(chunkSamples)
        val rng = Random(7)

        var ph1 = 0.0
        var ph2 = 0.0
        var ph3 = 0.0
        var engLp = 0f
        var engGain = 0f
        var hissGain = 0f
        var prevNoise = 0f
        var lastCrashSeq = crashTriggerSeq
        var lastNearMissSeq = nearMissTriggerSeq

        // Crash envelope state
        var crashTimer = -1f
        var boomLp = 0f
        var crunchLpA = 0f
        var crunchLpB = 0f

        // Near-miss ping state
        var chimeTimer = -1f
        var chimePhase = 0.0

        val invSr = 1f / sampleRate

        try {
            track.play()
            while (running.get()) {
                if (crashTriggerSeq != lastCrashSeq) {
                    lastCrashSeq = crashTriggerSeq
                    crashTimer = 0f
                }
                if (nearMissTriggerSeq != lastNearMissSeq) {
                    lastNearMissSeq = nearMissTriggerSeq
                    chimeTimer = 0f
                }

                val isMuted = muted
                val isPlaying = playing
                val v = targetSpeed
                val nitro = targetNitro
                val brake = targetBrake

                val rev = (v % 17f) / 17f
                val baseFreq = 45f + rev * 55f + v * 0.8f + (if (nitro) 16f else 0f)
                val lpCutoff = (300f + v * 14f + (if (nitro) 380f else 0f)).coerceIn(220f, 3600f)
                val lpAlpha = (1f - exp((-2f * PI * lpCutoff * invSr).toFloat())).coerceIn(0.02f, 0.9f)

                val desiredEngGain = if (!isMuted && isPlaying) (if (brake) 0.06f else 0.12f) else 0f
                val desiredHissGain = if (!isMuted && isPlaying) (if (nitro) 0.22f else (v * 0.0009f)) else 0f

                for (i in 0 until chunkSamples) {
                    engGain += (desiredEngGain - engGain) * 0.002f
                    hissGain += (desiredHissGain - hissGain) * 0.002f

                    val inc1 = (baseFreq * invSr).toDouble()
                    ph1 += inc1; if (ph1 >= 1.0) ph1 -= 1.0
                    ph2 += inc1 * 0.5; if (ph2 >= 1.0) ph2 -= 1.0
                    ph3 += inc1 * 1.51; if (ph3 >= 1.0) ph3 -= 1.0

                    // Sawtooth + square + detuned sawtooth
                    val osc = (ph1 * 2.0 - 1.0).toFloat() * 0.45f +
                        (if (ph2 < 0.5) 0.28f else -0.28f) +
                        (ph3 * 2.0 - 1.0).toFloat() * 0.35f
                    engLp += (osc - engLp) * lpAlpha

                    val white = rng.nextFloat() * 2f - 1f
                    // High-pass noise for wind/nitro rush
                    val hpNoise = white - prevNoise
                    prevNoise = white

                    var sample = engLp * engGain + hpNoise * hissGain

                    // Crash boom + layered metal crunch & shattering glass
                    if (crashTimer >= 0f) {
                        crashTimer += invSr
                        if (!isMuted) {
                            boomLp += (white - boomLp) * 0.18f
                            val boomEnv = exp(-crashTimer * 5.2f) * 0.72f
                            sample += boomLp * boomEnv

                            // Initial crunch + glass shatter echo layers
                            if (crashTimer < 0.45f) {
                                crunchLpA += (white - crunchLpA) * 0.52f
                                sample += (crunchLpA - boomLp) * exp(-crashTimer * 8f) * 0.55f
                            }
                            if (crashTimer in 0.05f..0.42f) {
                                val dt2 = crashTimer - 0.05f
                                sample += hpNoise * exp(-dt2 * 14f) * 0.40f
                            }
                            if (crashTimer in 0.20f..0.75f) {
                                val dt3 = crashTimer - 0.20f
                                crunchLpB += (white - crunchLpB) * 0.28f
                                sample += (crunchLpB - boomLp) * exp(-dt3 * 7f) * 0.36f
                            }
                        }
                        if (crashTimer > 1.15f) crashTimer = -1f
                    }

                    // Near-miss reward ping
                    if (chimeTimer >= 0f) {
                        chimeTimer += invSr
                        if (!isMuted) {
                            val freq = 620f + chimeTimer * 900f
                            chimePhase += (freq * invSr).toDouble()
                            val env = exp(-chimeTimer * 10f) * 0.14f
                            sample += sin(chimePhase * 2.0 * PI).toFloat() * env
                        }
                        if (chimeTimer > 0.28f) chimeTimer = -1f
                    }

                    val clamped = sample.coerceIn(-0.98f, 0.98f)
                    pcm[i] = (clamped * 32767f).toInt().toShort()
                }
                track.write(pcm, 0, chunkSamples)
            }
        } finally {
            try {
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }
    }
}
