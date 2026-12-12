using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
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

    private readonly VoiceIsolationProcessor _voiceAi = new();
    private IPAddress? _connectedPeerIp;
    public volatile bool LocalMute;
    public volatile float OutputGain = 1.0f;
    public NoiseMode NoiseMode
    {
        get => _voiceAi.Mode;
        set => _voiceAi.Mode = value;
    }
    public bool IsAiAvailable => _voiceAi.IsAvailable;
    public bool IsRunning => _cts is not null && !_cts.IsCancellationRequested;

    public event Action<string>? StatusChanged;
    public event Action<float, bool, bool, uint>? TelemetryUpdated;
    public event Action<bool>? RunningChanged;
    public event Action<double?, string?, bool?>? ControlSynced;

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

        _waveOut = new WasapiOut(mmDevice, AudioClientShareMode.Shared, useEventSync: true, latency: 25);
        var targetFormat = new WaveFormat(48000, 16, 1);
        _buffer = new BufferedWaveProvider(targetFormat)
        {
            DiscardOnBufferOverflow = true,
            BufferDuration = TimeSpan.FromMilliseconds(120)
        };

        _waveOut.Init(_buffer);

        RunningChanged?.Invoke(true);
        _ = RunDiscoveryBeaconAsync(Environment.MachineName, port, ct);
        _ = RunControlListenerAsync(ct);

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
                {
                    _connectedPeerIp = result.RemoteEndPoint.Address;
                    StatusChanged?.Invoke($"Connected via Wi-Fi ({result.RemoteEndPoint.Address})");
                }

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
                if (client.Client.RemoteEndPoint is IPEndPoint ep)
                    _connectedPeerIp = ep.Address;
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
        // Keep latency tight: if Wi-Fi bursts pile up > 70 ms in buffer, flush stale audio
        if (buffer.BufferedDuration > TimeSpan.FromMilliseconds(70))
        {
            buffer.ClearBuffer();
        }

        bool effectivelyMuted = LocalMute || frame.IsMuted;
        if (!effectivelyMuted)
        {
            byte[] data = frame.PcmPayload.ToArray();
            _voiceAi.ProcessPcm16(data, data.Length, OutputGain);
            buffer.AddSamples(data, 0, data.Length);
        }
        else if (!_playbackStarted)
        {
            byte[] silence = new byte[frame.PcmPayload.Length];
            buffer.AddSamples(silence, 0, silence.Length);
        }

        if (!_playbackStarted && buffer.BufferedDuration >= TimeSpan.FromMilliseconds(20))
        {
            _waveOut?.Play();
            _playbackStarted = true;
        }

        bool voiceDetected = !effectivelyMuted && (frame.GateOpen || _voiceAi.LastVadProbability >= 0.55f);
        TelemetryUpdated?.Invoke(frame.LevelDb, voiceDetected, effectivelyMuted, frame.Sequence);
    }

    public void SendControlSync(double sensitivityPct, NoiseMode mode, bool muted)
    {
        var ip = _connectedPeerIp;
        if (ip == null) return;
        _ = Task.Run(async () =>
        {
            try
            {
                string profile = mode switch
                {
                    NoiseMode.Studio => "STUDIO_CLEAN",
                    NoiseMode.Noisy => "NOISY_ROOM",
                    _ => "RAW"
                };
                string json = JsonSerializer.Serialize(new
                {
                    type = "control",
                    sensitivityPct = Math.Round(sensitivityPct),
                    mode = profile,
                    muted
                });
                byte[] bytes = Encoding.UTF8.GetBytes(json);
                using var udp = new UdpClient();
                await udp.SendAsync(bytes, bytes.Length, new IPEndPoint(ip, XMicProtocol.ControlPort));
            }
            catch
            {
                // Ignore transient network errors
            }
        });
    }

    private async Task RunControlListenerAsync(CancellationToken ct)
    {
        try
        {
            using var udp = new UdpClient(XMicProtocol.ControlPort);
            while (!ct.IsCancellationRequested)
            {
                var res = await udp.ReceiveAsync(ct);
                _connectedPeerIp ??= res.RemoteEndPoint.Address;
                string msg = Encoding.UTF8.GetString(res.Buffer);
                using var doc = JsonDocument.Parse(msg);
                var root = doc.RootElement;
                if (root.TryGetProperty("type", out var t) && t.GetString() == "control")
                {
                    double? pct = root.TryGetProperty("sensitivityPct", out var pEl) ? pEl.GetDouble() : null;
                    string? mode = root.TryGetProperty("mode", out var mEl) ? mEl.GetString() : null;
                    bool? muted = root.TryGetProperty("muted", out var muEl) ? muEl.GetBoolean() : null;
                    ControlSynced?.Invoke(pct, mode, muted);
                }
            }
        }
        catch
        {
            // Port busy or cancelled
        }
    }

    public void Dispose()
    {
        Stop();
        _voiceAi.Dispose();
    }
}
