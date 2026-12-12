using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text;
using NAudio.Wave;

namespace XMic.Receiver;

internal static class Program
{
    private static volatile bool _localMute;
    private static uint _lastUdpSeq;
    private static bool _hasReceivedUdp;

    private static async Task Main(string[] args)
    {
        Console.Title = "X Mic Receiver (Virtual Microphone Bridge)";
        Console.WriteLine("===================================================");
        Console.WriteLine("  X Mic - Open Source PC Virtual Mic Bridge (MIT)  ");
        Console.WriteLine("===================================================\n");

        int deviceIndex = SelectVirtualMicOutputDevice();
        if (deviceIndex == -99)
        {
            return;
        }

        int port = XMicProtocol.DefaultStreamPort;

        Console.WriteLine("\nSelect Connection Mode:");
        Console.WriteLine("  [1] Wi-Fi Auto-Discovery + UDP (Recommended)");
        Console.WriteLine("  [2] Wi-Fi TCP Server");
        Console.WriteLine("  [3] USB (Auto-runs adb forward -> 127.0.0.1:5155)");
        Console.Write("Choice (default 1): ");
        string? modeInput = Console.ReadLine()?.Trim();

        using var cts = new CancellationTokenSource();
        Console.CancelKeyPress += (_, e) =>
        {
            e.Cancel = true;
            cts.Cancel();
        };

        var waveFormat = new WaveFormat(48000, 16, 1);
        var bufferedProvider = new BufferedWaveProvider(waveFormat)
        {
            DiscardOnBufferOverflow = true,
            BufferDuration = TimeSpan.FromMilliseconds(160)
        };

        using var waveOut = new WaveOutEvent
        {
            DeviceNumber = deviceIndex,
            DesiredLatency = 45
        };
        waveOut.Init(bufferedProvider);
        waveOut.Play();

        _ = RunDiscoveryBeaconAsync(Environment.MachineName, port, cts.Token);

        _ = Task.Run(() =>
        {
            Console.WriteLine("\nControls: [M] Local Mute/Unmute | [Q] Quit\n");
            while (!cts.IsCancellationRequested)
            {
                if (!Console.KeyAvailable)
                {
                    Thread.Sleep(50);
                    continue;
                }
                var key = Console.ReadKey(intercept: true).Key;
                if (key == ConsoleKey.M)
                {
                    _localMute = !_localMute;
                }
                else if (key == ConsoleKey.Q)
                {
                    cts.Cancel();
                }
            }
        }, cts.Token);

        try
        {
            switch (modeInput)
            {
                case "2":
                    await RunTcpServerAsync(port, bufferedProvider, cts.Token);
                    break;
                case "3":
                    TrySetupAdbForward(port);
                    await RunUsbTcpClientAsync(port, bufferedProvider, cts.Token);
                    break;
                default:
                    await RunUdpListenerAsync(port, bufferedProvider, cts.Token);
                    break;
            }
        }
        catch (OperationCanceledException)
        {
            // Clean exit
        }

        Console.WriteLine("\nX Mic Receiver stopped.");
    }

    private static int SelectVirtualMicOutputDevice()
    {
        var virtualDevices = new List<(int Index, string Name)>();
        var speakerDevices = new List<(int Index, string Name)>();

        for (int i = 0; i < WaveOut.DeviceCount; i++)
        {
            var caps = WaveOut.GetCapabilities(i);
            bool isVirtualMic = caps.ProductName.Contains("CABLE", StringComparison.OrdinalIgnoreCase)
                                || caps.ProductName.Contains("VoiceMeeter", StringComparison.OrdinalIgnoreCase)
                                || caps.ProductName.Contains("Virtual", StringComparison.OrdinalIgnoreCase);
            if (isVirtualMic)
                virtualDevices.Add((i, caps.ProductName));
            else
                speakerDevices.Add((i, caps.ProductName));
        }

        if (virtualDevices.Count > 0)
        {
            Console.WriteLine("Virtual Microphone Output Detected (you will NOT hear yourself):");
            foreach (var dev in virtualDevices)
            {
                Console.WriteLine($"  [{dev.Index}] {dev.Name}  <-- Virtual Mic Input");
            }
            Console.WriteLine("  (Tip: In Discord/OBS/Windows, select 'CABLE Output' as your Microphone)");

            if (virtualDevices.Count == 1)
            {
                Console.WriteLine($"Auto-selected [{virtualDevices[0].Index}] {virtualDevices[0].Name}");
                return virtualDevices[0].Index;
            }

            Console.Write($"Select virtual mic device [{virtualDevices[0].Index}]: ");
            string? input = Console.ReadLine()?.Trim();
            if (int.TryParse(input, out int chosen) && chosen >= 0 && chosen < WaveOut.DeviceCount)
                return chosen;
            return virtualDevices[0].Index;
        }

        Console.ForegroundColor = ConsoleColor.Yellow;
        Console.WriteLine("WARNING: No Virtual Microphone driver (VB-Cable / VoiceMeeter) was found!");
        Console.ResetColor();
        Console.WriteLine("To use your phone as a real PC mic (without hearing yourself on your speakers),");
        Console.WriteLine("install the free VB-Cable driver (https://vb-audio.com/Cable/) and set");
        Console.WriteLine("'CABLE Output' as your Microphone in Discord / Windows / Games.\n");
        Console.WriteLine("What would you like to do?");
        Console.WriteLine("  [1] Open VB-Cable download page & exit (Recommended)");
        Console.WriteLine("  [2] Test / Monitor on Speakers anyway (you WILL hear yourself)");
        Console.Write("Choice [1]: ");
        string? action = Console.ReadLine()?.Trim();

        if (action != "2")
        {
            try
            {
                Process.Start(new ProcessStartInfo("https://vb-audio.com/Cable/") { UseShellExecute = true });
            }
            catch
            {
                Console.WriteLine("Open https://vb-audio.com/Cable/ in your browser to install VB-Cable.");
            }
            return -99;
        }

        Console.WriteLine("\nSpeaker / Monitor Devices:");
        foreach (var dev in speakerDevices)
        {
            Console.WriteLine($"  [{dev.Index}] {dev.Name}");
        }
        int fallback = speakerDevices.Count > 0 ? speakerDevices[0].Index : 0;
        Console.Write($"Select monitor device [{fallback}]: ");
        string? devInput = Console.ReadLine()?.Trim();
        if (int.TryParse(devInput, out int sel) && sel >= 0 && sel < WaveOut.DeviceCount)
            return sel;
        return fallback;
    }

    private static void TrySetupAdbForward(int port)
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
                Console.WriteLine($"ADB USB forward ready (tcp:{port} -> tcp:{port}).");
            }
        }
        catch
        {
            Console.WriteLine($"Could not auto-run adb. Run manually: adb forward tcp:{port} tcp:{port}");
        }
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
                // Ignore transient network errors
            }
            await Task.Delay(1500, ct);
        }
    }

    private static async Task RunUdpListenerAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        using var udp = new UdpClient(port);
        Console.WriteLine($"Listening for X Mic UDP stream on port {port} (Auto-Discovery active)...");

        while (!ct.IsCancellationRequested)
        {
            var result = await udp.ReceiveAsync(ct);
            if (XMicProtocol.TryParseFrame(result.Buffer, out var frame, out _))
            {
                // Drop out-of-order / duplicate UDP packets to prevent audio glitches
                if (_hasReceivedUdp && (int)(frame.Sequence - _lastUdpSeq) <= 0)
                {
                    continue;
                }
                _lastUdpSeq = frame.Sequence;
                _hasReceivedUdp = true;
                HandleFrame(frame, buffer);
            }
        }
    }

    private static async Task RunTcpServerAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        var listener = new TcpListener(IPAddress.Any, port);
        listener.Start();
        Console.WriteLine($"Listening for X Mic TCP connection on port {port}...");

        while (!ct.IsCancellationRequested)
        {
            using TcpClient client = await listener.AcceptTcpClientAsync(ct);
            client.NoDelay = true;
            Console.WriteLine($"\nConnected: {client.Client.RemoteEndPoint}");
            await ReadTcpStreamAsync(client.GetStream(), buffer, ct);
            Console.WriteLine("\nClient disconnected. Waiting for next connection...");
        }
    }

    private static async Task RunUsbTcpClientAsync(int port, BufferedWaveProvider buffer, CancellationToken ct)
    {
        Console.WriteLine($"Connecting to USB phone via 127.0.0.1:{port}...");
        while (!ct.IsCancellationRequested)
        {
            try
            {
                using var client = new TcpClient { NoDelay = true };
                await client.ConnectAsync(IPAddress.Loopback, port, ct);
                Console.WriteLine("USB Connected!");
                await ReadTcpStreamAsync(client.GetStream(), buffer, ct);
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

    private static async Task ReadTcpStreamAsync(NetworkStream stream, BufferedWaveProvider buffer, CancellationToken ct)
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
                {
                    Buffer.BlockCopy(recvBuf, offset, recvBuf, 0, remaining);
                }
                bufferedLen = remaining;
            }
        }
    }

    private static void HandleFrame(XMicFrame frame, BufferedWaveProvider buffer)
    {
        if (!_localMute && !frame.IsMuted)
        {
            byte[] data = frame.PcmPayload.ToArray();
            buffer.AddSamples(data, 0, data.Length);
        }

        if (frame.Sequence % 10 == 0)
        {
            int bars = (int)Math.Clamp((frame.LevelDb + 60f) / 3f, 0, 20);
            string meter = new string('#', bars) + new string('-', 20 - bars);
            string state = (_localMute || frame.IsMuted) ? "MUTED" : (frame.GateOpen ? "LIVE " : "GATE ");
            Console.Write($"\r[{meter}] {frame.LevelDb,6:F1} dB | {state} | Seq {frame.Sequence}   ");
        }
    }
}
