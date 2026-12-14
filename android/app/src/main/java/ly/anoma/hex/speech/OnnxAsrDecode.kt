package ly.anoma.hex.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer

/** The two models' decode paths, on their onnxruntime sessions alone: no Android dependency, so a JVM unit test runs
 * the same code on the same model files as the phone will. Both start as onnx-asr does — int16 samples to [-1, 1)
 * floats, its bundled preprocessor ONNX for the features — then part: the Conformer TDT's greedy loop, or the CTC
 * collapse. */
internal object OnnxAsrDecode {
    private fun features(environment: OrtEnvironment, preprocessor: OrtSession, pcm: ShortArray, count: Int):
            Pair<OnnxTensor, OnnxTensor> {
        val waveform = FloatArray(count) { pcm[it] / 32768f }
        val audio = OnnxTensor.createTensor(environment, FloatBuffer.wrap(waveform), longArrayOf(1, count.toLong()))
        val lens = OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(count.toLong())), longArrayOf(1))
        return audio to lens
    }

    private fun floats(tensor: OnnxTensor): FloatArray {
        val buffer = tensor.floatBuffer
        val values = FloatArray(buffer.remaining())
        buffer.get(values)
        return values
    }

    /** NeMo Conformer TDT (onnx-asr's NemoConformerTdt): the encoder over the preprocessed features, then greedy
     * decoding with the decoder_joint — one run per frame the durations walk, the state kept only when a token was
     * emitted. Returns null when [abandoned] stopped it for [job]. */
    fun tdt(environment: OrtEnvironment, preprocessor: OrtSession, encoder: OrtSession, decoderJoint: OrtSession,
            vocab: AsrVocab, config: AsrConfig, pcm: ShortArray, count: Int, abandoned: (Long) -> Boolean, job: Long): String? {
        val size = vocab.tokens.size
        val (audio, lens) = features(environment, preprocessor, pcm, count)
        audio.use { audioIn -> lens.use { lensIn ->
            preprocessor.run(mapOf("waveforms" to audioIn, "waveforms_lens" to lensIn)).use { out ->
                val features = out.get("features").get() as OnnxTensor
                encoder.run(mapOf("audio_signal" to features, "length" to out.get("features_lens").get() as OnnxTensor)).use { encoded ->
                    val outputs = (encoded.get("outputs").get() as OnnxTensor).floatBuffer
                    // The encoder writes [1, 1024, T]; the loop walks frames, so transpose to T × 1024.
                    val stride = outputs.remaining() / 1024
                    val encodings = FloatArray(stride * 1024)
                    for (f in 0 until 1024) for (t in 0 until stride) encodings[t * 1024 + f] = outputs.get(f * stride + t)
                    val frames = (encoded.get("encoded_lengths").get() as OnnxTensor).longBuffer.get().toInt().coerceAtMost(stride)
                    // The decoder state (input_states_1 and _2, [2, 1, 640]), zeroed as onnx-asr's _create_state is.
                    val state1 = FloatArray(2 * 640)
                    val state2 = FloatArray(2 * 640)
                    var last = vocab.blank
                    val ids = tdtGreedy(frames, vocab.blank, config.maxTokensPerStep, size) { frame ->
                        if (abandoned(job)) return null
                        OnnxTensor.createTensor(environment, FloatBuffer.wrap(encodings, frame * 1024, 1024),
                            longArrayOf(1, 1024, 1)).use { encoding ->
                        OnnxTensor.createTensor(environment, IntBuffer.wrap(intArrayOf(last)), longArrayOf(1, 1)).use { target ->
                        OnnxTensor.createTensor(environment, IntBuffer.wrap(intArrayOf(1)), longArrayOf(1)).use { length ->
                        OnnxTensor.createTensor(environment, FloatBuffer.wrap(state1), longArrayOf(2, 1, 640)).use { carried1 ->
                        OnnxTensor.createTensor(environment, FloatBuffer.wrap(state2), longArrayOf(2, 1, 640)).use { carried2 ->
                            decoderJoint.run(mapOf("encoder_outputs" to encoding, "targets" to target, "target_length" to length,
                                "input_states_1" to carried1, "input_states_2" to carried2)).use { joint ->
                                val logits = floats(joint.get("outputs").get() as OnnxTensor)
                                val decision = tdtDecision(logits, size)
                                if (decision.token != vocab.blank) {
                                    (joint.get("output_states_1").get() as OnnxTensor).floatBuffer.get(state1)
                                    (joint.get("output_states_2").get() as OnnxTensor).floatBuffer.get(state2)
                                    last = decision.token
                                }
                                logits
                            }
                        } } } } }
                    }
                    return asrText(vocab, ids).ifBlank { null }
                }
            }
        } }
    }

    /** GigaAM's CTC (onnx-asr's GigaamV2Ctc): log-probabilities over the features, then greedy collapsing. */
    fun ctc(environment: OrtEnvironment, preprocessor: OrtSession, model: OrtSession, vocab: AsrVocab, config: AsrConfig,
            pcm: ShortArray, count: Int): String? {
        val size = vocab.tokens.size
        val (audio, lens) = features(environment, preprocessor, pcm, count)
        audio.use { audioIn -> lens.use { lensIn ->
            preprocessor.run(mapOf("waveforms" to audioIn, "waveforms_lens" to lensIn)).use { out ->
                model.run(mapOf("features" to out.get("features").get() as OnnxTensor,
                    "feature_lengths" to out.get("features_lens").get() as OnnxTensor)).use { decoded ->
                    val logits = floats(decoded.get("log_probs").get() as OnnxTensor)
                    val rows = logits.size / size
                    // onnx-asr masks the frames past the subsampled feature length, as the model may pad.
                    val featuresLens = (out.get("features_lens").get() as OnnxTensor).longBuffer.get().toInt()
                    val frames = ((featuresLens - 1) / config.subsamplingFactor + 1).coerceIn(0, rows)
                    return asrText(vocab, ctcTokens(logits, frames, size, vocab.blank)).ifBlank { null }
                }
            }
        } }
    }

    /** GigaAM v4 RNN-T (onnx-asr's GigaamV2Rnnt): encoder over the preprocessed features, then greedy RNN-T decoding
     * with separate decoder and joint sessions. The decoder output is reused across blank frames since its inputs
     * (last non-blank token and LSTM state) only change when a token is emitted. Returns null when [abandoned]
     * stopped it for [job]. */
    fun rnnt(environment: OrtEnvironment, preprocessor: OrtSession, encoder: OrtSession, decoder: OrtSession,
             joint: OrtSession, vocab: AsrVocab, config: AsrConfig, pcm: ShortArray, count: Int,
             abandoned: (Long) -> Boolean, job: Long): String? {
        val size = vocab.tokens.size
        val (audio, lens) = features(environment, preprocessor, pcm, count)
        audio.use { audioIn -> lens.use { lensIn ->
            preprocessor.run(mapOf("waveforms" to audioIn, "waveforms_lens" to lensIn)).use { out ->
                val features = out.get("features").get() as OnnxTensor
                val featuresLens = out.get("features_lens").get() as OnnxTensor
                encoder.run(mapOf("audio_signal" to features, "length" to featuresLens)).use { encoded ->
                    val encTensor = encoded.get("encoded").get() as OnnxTensor
                    val encShape = encTensor.info.shape
                    val dim = encShape[1].toInt()
                    val stride = encShape[2].toInt()
                    val encBuf = encTensor.floatBuffer
                    val encodings = FloatArray(stride * dim)
                    for (f in 0 until dim) for (t in 0 until stride) encodings[t * dim + f] = encBuf.get(f * stride + t)
                    val frames = (encoded.get("encoded_len").get() as OnnxTensor).intBuffer.get().coerceIn(0, stride)
                    if (frames == 0) return null

                    val predHidden = 320
                    val h = FloatArray(predHidden)
                    val c = FloatArray(predHidden)
                    val nextH = FloatArray(predHidden)
                    val nextC = FloatArray(predHidden)
                    val decOut = FloatArray(predHidden)

                    fun stepDecoder(token: Int) {
                        OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(token.toLong())), longArrayOf(1, 1)).use { xIn ->
                        OnnxTensor.createTensor(environment, FloatBuffer.wrap(h), longArrayOf(1, 1, predHidden.toLong())).use { hIn ->
                        OnnxTensor.createTensor(environment, FloatBuffer.wrap(c), longArrayOf(1, 1, predHidden.toLong())).use { cIn ->
                            decoder.run(mapOf("x" to xIn, "h.1" to hIn, "c.1" to cIn)).use { dec ->
                                (dec.get("dec").get() as OnnxTensor).floatBuffer.get(decOut)
                                (dec.get("h").get() as OnnxTensor).floatBuffer.get(nextH)
                                (dec.get("c").get() as OnnxTensor).floatBuffer.get(nextC)
                            }
                        } } }
                    }

                    stepDecoder(vocab.blank)
                    val tokens = IntArray(frames * config.maxTokensPerStep + 1)
                    var emittedTotal = 0
                    for (t in 0 until frames) {
                        var emitted = 0
                        while (emitted < config.maxTokensPerStep) {
                            if (abandoned(job)) return null
                            val token = OnnxTensor.createTensor(environment, FloatBuffer.wrap(encodings, t * dim, dim),
                                longArrayOf(1, dim.toLong(), 1)).use { encIn ->
                            OnnxTensor.createTensor(environment, FloatBuffer.wrap(decOut),
                                longArrayOf(1, predHidden.toLong(), 1)).use { decIn ->
                                joint.run(mapOf("enc" to encIn, "dec" to decIn)).use { j ->
                                    argmax(floats(j.get("joint").get() as OnnxTensor), 0, size)
                                }
                            } }
                            if (token == vocab.blank) break
                            tokens[emittedTotal++] = token
                            emitted++
                            System.arraycopy(nextH, 0, h, 0, predHidden)
                            System.arraycopy(nextC, 0, c, 0, predHidden)
                            stepDecoder(token)
                        }
                    }
                    return asrText(vocab, tokens.copyOf(emittedTotal)).ifBlank { null }
                }
            }
        } }
    }
}
