using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace XMic.Receiver;

public enum ReceiverMode
{
    WifiUdp,
    WifiTcp,
    UsbAdb
}

public readonly record struct AudioDeviceItem(string DeviceId, string Name, bool IsVirtualMic)
{
    public override string ToString() => IsVirtualMic ? $"{Name} (Virtual Mic)" : $"{Name} (Speaker)";
}

public sealed class AudioReceiverEngine : IDisposable
{
    private CancellationTokenSource? _cts;
    private IWavePlayer? _waveOut;
    private BufferedWaveProvider? _buffer;
    private uint _lastUdpSeq;
    private bool _hasReceivedUdp;
    private bool _playbackStarted;

    public volatile bool LocalMute;
    public volatile float OutputGain = 1.0f;
    public bool IsRunning => _cts is not null && !_cts.IsCancellationRequested;

    public event Action<string>? StatusChanged;
    public event Action<float, bool, bool, uint>? TelemetryUpdated;
    public event Action<bool>? RunningChanged;

    public static List<AudioDeviceItem> GetOutputDevices()
    {
        var list = new List<AudioDeviceItem>();
        try
        {
            using var enumerator = new MMDeviceEnumerator();
            foreach (var dev in enumerator.EnumerateAudioEndPoints(DataFlow.Render, DeviceState.Active))
            {
                bool isVirtual = dev.FriendlyName.Contains("CABLE Input", StringComparison.OrdinalIgnoreCase)
                                 || dev.FriendlyName.Contains("VB-Audio", StringComparison.OrdinalIgnoreCase)
                                 || dev.FriendlyName.Contains("VoiceMeeter", StringComparison.OrdinalIgnoreCase);
                list.Add(new AudioDeviceItem(dev.ID, dev.FriendlyName, isVirtual));
            }
        }
        catch
        {
            // Ignore enumeration failure
        }
        return list;
    }

    public void Start(string deviceId, int port, ReceiverMode mode)
    {
        Stop();

        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        _hasReceivedUdp = false;
        _lastUdpSeq = 0;
        _playbackStarted = false;

        using var enumerator = new MMDeviceEnumerator();
        var mmDevice = enumerator.GetDevice(deviceId);

        _waveOut = new WasapiOut(mmDevice, AudioClientShareMode.Shared, useEventSync: true, latency: 60);
        var targetFormat = _waveOut is WasapiOut ? new WaveFormat(48000, 16, 1) : new WaveFormat(48000, 16, 1);
        _buffer = new BufferedWaveProvider(targetFormat)
        {
            DiscardOnBufferOverflow = true,
            BufferDuration = TimeSpan.FromMilliseconds(400)
        };

        _waveOut.Init(_buffer);

        RunningChanged?.Invoke(true);
        _ = RunDiscoveryBeaconAsync(Environment.MachineName, port, ct);

        _ = Task.Run(async () =>
        {
            try
            {
                switch (mode)
                {
                    case ReceiverMode.WifiTcp:
                        await RunTcpServerAsync(port, _buffer, ct);
                        break;
                    case ReceiverMode.UsbAdb:
                        TrySetupAdbForward(port);
                        await RunUsbTcpClientAsync(port, _buffer, ct);
                        break;
                    default:
                        await RunUdpListenerAsync(port, _buffer, ct);
                        break;
                }
            }
            catch (OperationCanceledException)
            {
                // Normal stop
            }
            catch (Exception ex)
            {
                StatusChanged?.Invoke($"Error: {ex.Message}");
            }
            finally
            {
                RunningChanged?.Invoke(false);
            }
        }, ct);
    }

    public void Stop()
    {
        _cts?.Cancel();
        _cts?.Dispose();
        _cts = null;

        try { _waveOut?.Stop(); } catch { }
        _waveOut?.Dispose();
        _waveOut = null;
        _buffer = null;

        RunningChanged?.Invoke(false);
        StatusChanged?.Invoke("Offline");
    }

    private void TrySetupAdbForward(int port)
    {
        string localAdb = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Android", "Sdk", "platform-tools", "adb.exe");
        string adbExe = File.Exists(localAdb) ? localAdb : "adb";

        try
        {
            var psi = new ProcessStartInfo(adbExe, $"forward tcp:{port} tcp:{port}")
            {
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true
            };
            using var proc = Process.Start(psi);
            proc?.WaitForExit(3000);
            if (proc?.ExitCode == 0)
            {
                StatusChanged?.Invoke($"USB forward ready (tcp:{port}) — waiting for phone...");
                return;
            }
        }
        catch
        {
            // Ignore and show manual hint
        }
        StatusChanged?.Invoke($"Waiting for USB (run: adb forward tcp:{port} tcp:{port})");
    }

    private static async Task RunDiscoveryBeaconAsync(string machineName, int streamPort, CancellationToken ct)
    {
        using var udp = new UdpClient { EnableBroadcast = true };
        byte[] beacon = Encoding.UTF8.GetBytes(XMicProtocol.BuildDiscoveryBeacon(machineName, streamPort));
        var endpoint = new IPEndPoint(IPAddress.Broadcast, XMicProtocol.DiscoveryPort);

        while (!ct.IsCancellationRequested)
        {
            try
            {
                await udp.SendAsync(beacon, beacon.Length, endpoint);
            }
            catch
            {
                // Ignore transient errors
            }
            await Task.Delay(1500, ct);
        }
    }

    private async Task RunUdpListenerAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        using var udp = new UdpClient(port);
        StatusChanged?.Invoke($"Listening UDP :{port} (Auto-Discovery active)");

        while (!ct.IsCancellationRequested)
        {
            var result = await udp.ReceiveAsync(ct);
            if (XMicProtocol.TryParseFrame(result.Buffer, out var frame, out _))
            {
                if (_hasReceivedUdp && (int)(frame.Sequence - _lastUdpSeq) <= 0)
                    continue;

                if (!_hasReceivedUdp)
                    StatusChanged?.Invoke($"Connected via Wi-Fi ({result.RemoteEndPoint.Address})");

                _lastUdpSeq = frame.Sequence;
                _hasReceivedUdp = true;
                HandleFrame(frame, buffer);
            }
        }
    }

    private async Task RunTcpServerAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        var listener = new TcpListener(IPAddress.Any, port);
        listener.Start();
        StatusChanged?.Invoke($"Listening TCP :{port}...");

        try
        {
            while (!ct.IsCancellationRequested)
            {
                using TcpClient client = await listener.AcceptTcpClientAsync(ct);
                client.NoDelay = true;
                StatusChanged?.Invoke($"Connected TCP ({client.Client.RemoteEndPoint})");
                await ReadTcpStreamAsync(client.GetStream(), buffer, ct);
                StatusChanged?.Invoke($"Disconnected — listening TCP :{port}...");
            }
        }
        finally
        {
            listener.Stop();
        }
    }

    private async Task RunUsbTcpClientAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                using var client = new TcpClient { NoDelay = true };
                await client.ConnectAsync(IPAddress.Loopback, port, ct);
                StatusChanged?.Invoke("Connected via USB (ADB)");
                await ReadTcpStreamAsync(client.GetStream(), buffer, ct);
                StatusChanged?.Invoke("USB disconnected — retrying...");
            }
            catch (OperationCanceledException)
            {
                throw;
            }
            catch
            {
                await Task.Delay(1000, ct);
            }
        }
    }

    private async Task ReadTcpStreamAsync(NetworkStream stream, BufferedWaveProvider buffer, CancellationToken ct)
    {
        byte[] recvBuf = new byte[8192];
        int bufferedLen = 0;

        while (!ct.IsCancellationRequested)
        {
            int read = await stream.ReadAsync(recvBuf.AsMemory(bufferedLen, recvBuf.Length - bufferedLen), ct);
            if (read == 0) break;
            bufferedLen += read;

            int offset = 0;
            while (XMicProtocol.TryParseFrame(recvBuf.AsSpan(offset, bufferedLen - offset), out var frame, out int consumed))
            {
                HandleFrame(frame, buffer);
                offset += consumed;
            }

            if (offset > 0)
            {
                int remaining = bufferedLen - offset;
                if (remaining > 0)
                    Buffer.BlockCopy(recvBuf, offset, recvBuf, 0, remaining);
                bufferedLen = remaining;
            }
        }
    }

    private void HandleFrame(XMicFrame frame, BufferedWaveProvider buffer)
    {
        bool effectivelyMuted = LocalMute || frame.IsMuted;
        if (!effectivelyMuted)
        {
            byte[] data = frame.PcmPayload.ToArray();
            float gain = OutputGain;
            if (Math.Abs(gain - 1.0f) > 0.02f)
            {
                for (int i = 0; i + 1 < data.Length; i += 2)
                {
                    short sample = (short)(data[i] | (data[i + 1] << 8));
                    int scaled = Math.Clamp((int)(sample * gain), short.MinValue, short.MaxValue);
                    data[i] = (byte)(scaled & 0xFF);
                    data[i + 1] = (byte)((scaled >> 8) & 0xFF);
                }
            }
            buffer.AddSamples(data, 0, data.Length);
        }
        else if (!_playbackStarted)
        {
            byte[] silence = new byte[frame.PcmPayload.Length];
            buffer.AddSamples(silence, 0, silence.Length);
        }

        if (!_playbackStarted && buffer.BufferedDuration >= TimeSpan.FromMilliseconds(60))
        {
            _waveOut?.Play();
            _playbackStarted = true;
        }

        TelemetryUpdated?.Invoke(frame.LevelDb, frame.GateOpen, effectivelyMuted, frame.Sequence);
    }

    public void Dispose() => Stop();
}
