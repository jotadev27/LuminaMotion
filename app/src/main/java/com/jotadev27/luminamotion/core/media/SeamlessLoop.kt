package com.jotadev27.luminamotion.core.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput

/**
 * Keeps videos saved from TikTok and similar apps looping without a pause.
 *
 * Their audio track has its first ~0.1 s trimmed. ExoPlayer plays such files
 * by restarting both decoders at every loop, which freezes the picture for a
 * moment (longer on budget phones). That precise cut isn't worth a pause, so
 * the trimmed audio is left out here, before it reaches the decoder, and the
 * track is no longer reported as needing the restart. Only whole audio frames
 * can be left out, so the sound may lose up to 0.05 s at the start.
 *
 * Trimmed *video* still gets the restart: it can't be left out, the pictures
 * after it are built from it.
 */
@OptIn(UnstableApi::class)
internal class SeamlessLoopExtractorsFactory : ExtractorsFactory {

    private val default = DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> =
        default.createExtractors().seamless()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        default.createExtractors(uri, responseHeaders).seamless()

    private fun Array<Extractor>.seamless(): Array<Extractor> =
        Array(size) { SeamlessLoopExtractor(this[it]) }
}

@OptIn(UnstableApi::class)
private class SeamlessLoopExtractor(private val inner: Extractor) : Extractor {
    override fun sniff(input: ExtractorInput) = inner.sniff(input)
    override fun getSniffFailureDetails() = inner.sniffFailureDetails
    override fun init(output: ExtractorOutput) = inner.init(Output(output))
    override fun read(input: ExtractorInput, seekPosition: PositionHolder) = inner.read(input, seekPosition)
    override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)
    override fun release() = inner.release()
    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation

    private class Output(private val inner: ExtractorOutput) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput {
            val track = inner.track(id, type)
            return if (type == C.TRACK_TYPE_AUDIO) AudioTrack(track) else track
        }

        override fun endTracks() = inner.endTracks()
        override fun seekMap(seekMap: SeekMap) = inner.seekMap(seekMap)
    }

    private class AudioTrack(private val inner: TrackOutput) : TrackOutput by inner {
        private var isTrimmed = false

        override fun format(format: Format) {
            isTrimmed = format.hasPrerollSamples
            inner.format(
                if (isTrimmed) format.buildUpon().setHasPrerollSamples(false).build() else format,
            )
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            // Trimmed samples are those before the start of the video. Data
            // without its metadata is simply skipped by the queue.
            if (isTrimmed && timeUs < 0) return
            inner.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }
    }
}
