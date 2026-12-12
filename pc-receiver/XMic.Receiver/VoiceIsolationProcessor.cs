using RNNoise.NET;

namespace XMic.Receiver;

public enum NoiseMode
{
    Off,
    Studio,
    Noisy
}

/// <summary>
/// Real-time AI Voice Isolation powered by Xiph/Mozilla RNNoise (48 kHz mono, 480-sample / 10ms frames).
/// Returns AI Voice Activity Detection (VAD) probability to silence background noise & distant chatter.
/// </summary>
public sealed class VoiceIsolationProcessor : IDisposable
{
    private const int FrameSize = 480; // 10 ms at 48 kHz
    private IntPtr _state;
    private readonly float[] _inBuf = new float[FrameSize];
    private readonly float[] _outBuf = new float[FrameSize];
    private int _pending;
    private float _vadEnvelope = 1.0f;
    private int _vadHoldFrames;

    public volatile NoiseMode Mode = NoiseMode.Studio;
    public float LastVadProbability { get; private set; }

    public VoiceIsolationProcessor()
    {
        try
        {
            _state = Native.rnnoise_create(IntPtr.Zero);
        }
        catch
        {
            _state = IntPtr.Zero;
        }
    }

    public bool IsAvailable => _state != IntPtr.Zero;

    /// <summary>
    /// Processes 16-bit little-endian PCM in-place.
    /// </summary>
    public unsafe void ProcessPcm16(byte[] pcmBytes, int byteCount, float gain)
    {
        var mode = Mode;
        bool useAi = mode != NoiseMode.Off && _state != IntPtr.Zero;
        bool useVadGate = mode == NoiseMode.Noisy;

        int sampleCount = byteCount / 2;
        if (!useAi)
        {
            ApplyGainOnly(pcmBytes, sampleCount, gain);
            LastVadProbability = 1.0f;
            return;
        }

        // Write denoised output back in-place using a fixed 480-sample frame pipeline
        fixed (float* pIn = _inBuf)
        fixed (float* pOut = _outBuf)
        {
            int writeIdx = 0;
            for (int i = 0; i < sampleCount; i++)
            {
                short sample = (short)(pcmBytes[i * 2] | (pcmBytes[i * 2 + 1] << 8));
                _inBuf[_pending++] = sample; // RNNoise expects float range [-32768, 32767]

                if (_pending == FrameSize)
                {
                    float vad = Native.rnnoise_process_frame(_state, pOut, pIn);
                    LastVadProbability = vad;
                    _pending = 0;

                    if (useVadGate)
                    {
                        if (vad >= 0.58f)
                        {
                            _vadHoldFrames = 14; // ~140ms hold so consonants/words stay natural
                        }
                        else if (_vadHoldFrames > 0)
                        {
                            _vadHoldFrames--;
                        }
                    }

                    float targetEnv = (!useVadGate || _vadHoldFrames > 0) ? 1.0f : 0.0f;
                    float coeff = targetEnv > _vadEnvelope ? 0.12f : 0.01f;

                    for (int j = 0; j < FrameSize; j++)
                    {
                        _vadEnvelope += coeff * (targetEnv - _vadEnvelope);
                        float scaled = _outBuf[j] * gain * _vadEnvelope;
                        short outSample = (short)Math.Clamp((int)scaled, short.MinValue, short.MaxValue);
                        int pos = (writeIdx + j) * 2;
                        if (pos + 1 < byteCount)
                        {
                            pcmBytes[pos] = (byte)(outSample & 0xFF);
                            pcmBytes[pos + 1] = (byte)((outSample >> 8) & 0xFF);
                        }
                    }
                    writeIdx += FrameSize;
                }
            }
        }
    }

    private static void ApplyGainOnly(byte[] pcmBytes, int sampleCount, float gain)
    {
        if (Math.Abs(gain - 1.0f) <= 0.02f) return;
        for (int i = 0; i < sampleCount; i++)
        {
            short sample = (short)(pcmBytes[i * 2] | (pcmBytes[i * 2 + 1] << 8));
            int scaled = Math.Clamp((int)(sample * gain), short.MinValue, short.MaxValue);
            pcmBytes[i * 2] = (byte)(scaled & 0xFF);
            pcmBytes[i * 2 + 1] = (byte)((scaled >> 8) & 0xFF);
        }
    }

    public void Dispose()
    {
        if (_state != IntPtr.Zero)
        {
            try { Native.rnnoise_destroy(_state); } catch { }
            _state = IntPtr.Zero;
        }
    }
}
