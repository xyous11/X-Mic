using System.Net;
using System.Net.Sockets;
using System.Text;
using NAudio.Wave;

namespace XMic.Receiver;

internal static class Program
{
    private static volatile bool _localMute;

    private static async Task Main(string[] args)
    {
        Console.Title = "X Mic Receiver";
        Console.WriteLine("==========================================");
        Console.WriteLine("  X Mic - Open Source PC Receiver (MIT)   ");
        Console.WriteLine("==========================================\n");

        int deviceIndex = SelectOutputDevice();
        int port = XMicProtocol.DefaultStreamPort;

        Console.WriteLine("\nSelect Connection Mode:");
        Console.WriteLine("  [1] Wi-Fi Auto-Discovery + UDP (Recommended)");
        Console.WriteLine("  [2] Wi-Fi TCP Server");
        Console.WriteLine("  [3] USB (ADB Forward -> 127.0.0.1:5155)");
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
            BufferDuration = TimeSpan.FromMilliseconds(200)
        };

        using var waveOut = new WaveOutEvent
        {
            DeviceNumber = deviceIndex,
            DesiredLatency = 40
        };
        waveOut.Init(bufferedProvider);
        waveOut.Play();

        // Start LAN auto-discovery beacon so Android finds this PC automatically
        _ = RunDiscoveryBeaconAsync(Environment.MachineName, port, cts.Token);

        // Keyboard controls loop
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

    private static int SelectOutputDevice()
    {
        Console.WriteLine("Available Audio Output Devices:");
        int recommended = -1;
        for (int i = 0; i < WaveOut.DeviceCount; i++)
        {
            var caps = WaveOut.GetCapabilities(i);
            bool isVirtualCable = caps.ProductName.Contains("CABLE", StringComparison.OrdinalIgnoreCase)
                                  || caps.ProductName.Contains("VoiceMeeter", StringComparison.OrdinalIgnoreCase);
            if (isVirtualCable && recommended == -1)
                recommended = i;

            string tag = isVirtualCable ? "  <-- Virtual Mic (Recommended)" : "";
            Console.WriteLine($"  [{i}] {caps.ProductName}{tag}");
        }

        if (WaveOut.DeviceCount == 0)
        {
            Console.WriteLine("  No audio output devices found!");
            return -1;
        }

        int defaultChoice = recommended >= 0 ? recommended : 0;
        Console.Write($"Select output device [{defaultChoice}]: ");
        string? input = Console.ReadLine()?.Trim();
        if (int.TryParse(input, out int chosen) && chosen >= 0 && chosen < WaveOut.DeviceCount)
            return chosen;

        return defaultChoice;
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
        Console.WriteLine($"Connecting to USB phone via 127.0.0.1:{port} (ensure 'adb forward tcp:{port} tcp:{port}' is running)...");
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
