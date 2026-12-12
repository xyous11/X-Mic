using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace XMic.Receiver;

public partial class MainWindow : Window
{
    private const string VbCableZipUrl = "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack43.zip";
    private readonly AudioReceiverEngine _engine = new();
    private ReceiverMode _selectedMode = ReceiverMode.WifiUdp;
    private AudioDeviceItem? _selectedDevice;

    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized += (_, _) => EnableWindows11GlassBackdrop();
        AutoSelectVirtualMic();

        _engine.StatusChanged += status => Dispatcher.Invoke(() => StatusText.Text = status);
        _engine.RunningChanged += running => Dispatcher.Invoke(() => UpdateRunningUi(running));
        _engine.TelemetryUpdated += (db, gateOpen, muted, _) => Dispatcher.Invoke(() => UpdateMeter(db, gateOpen, muted));

        Closed += (_, _) => _engine.Dispose();
    }

    private void EnableWindows11GlassBackdrop()
    {
        try
        {
            var hwnd = new WindowInteropHelper(this).Handle;
            int dark = 1;
            DwmSetWindowAttribute(hwnd, 20 /* DWMWA_USE_IMMERSIVE_DARK_MODE */, ref dark, sizeof(int));
            int backdrop = 3; // DWMSBT_TRANSIENTWINDOW (Acrylic)
            DwmSetWindowAttribute(hwnd, 38 /* DWMWA_SYSTEMBACKDROP_TYPE */, ref backdrop, sizeof(int));
        }
        catch
        {
            // Fallback on older Windows versions
        }
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

    private void AutoSelectVirtualMic()
    {
        var devices = AudioReceiverEngine.GetOutputDevices();
        _selectedDevice = devices.FirstOrDefault(d => d.IsVirtualMic);

        if (_selectedDevice is { IsVirtualMic: true })
        {
            NoVirtualMicBanner.Visibility = Visibility.Collapsed;
            DriverReadyPill.Visibility = Visibility.Visible;
        }
        else
        {
            _selectedDevice = devices.FirstOrDefault();
            NoVirtualMicBanner.Visibility = Visibility.Visible;
            DriverReadyPill.Visibility = Visibility.Collapsed;
        }
    }

    private async void InstallVbCable_Click(object sender, RoutedEventArgs e)
    {
        InstallDriverBtn.IsEnabled = false;
        InstallDriverBtn.Content = "Installing Silently...";
        try
        {
            await RunVbCableSetupAsync(uninstall: false);
            AutoSelectVirtualMic();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Auto-install failed: {ex.Message}", "X Mic");
        }
        finally
        {
            InstallDriverBtn.IsEnabled = true;
            InstallDriverBtn.Content = "Install Virtual Mic Driver (Silent)";
        }
    }

    public static async Task RunVbCableSetupAsync(bool uninstall)
    {
        string? previousPlaybackId = uninstall ? null : WindowsAudioEndpointHelper.GetDefaultPlaybackDeviceId();

        string workDir = Path.Combine(Path.GetTempPath(), "XMicVBCable");
        Directory.CreateDirectory(workDir);
        string zipPath = Path.Combine(workDir, "vbcable.zip");
        string setupExe = Path.Combine(workDir, Environment.Is64BitOperatingSystem ? "VBCABLE_Setup_x64.exe" : "VBCABLE_Setup.exe");

        if (!File.Exists(setupExe))
        {
            using var http = new HttpClient();
            byte[] data = await http.GetByteArrayAsync(VbCableZipUrl);
            await File.WriteAllBytesAsync(zipPath, data);
            ZipFile.ExtractToDirectory(zipPath, workDir, overwriteFiles: true);
        }

        var psi = new ProcessStartInfo(setupExe)
        {
            UseShellExecute = true,
            Verb = "runas",
            WindowStyle = ProcessWindowStyle.Hidden,
            Arguments = uninstall ? "-u -h" : "-i -h"
        };
        using var proc = Process.Start(psi);
        if (proc != null)
        {
            await proc.WaitForExitAsync();
        }

        if (!uninstall)
        {
            await Task.Delay(800);
            WindowsAudioEndpointHelper.RenameVirtualMicEndpoints();
            WindowsAudioEndpointHelper.RestorePlaybackDevice(previousPlaybackId);
        }
    }

    private void TabWifiUdp_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.WifiUdp);
    private void TabWifiTcp_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.WifiTcp);
    private void TabUsb_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.UsbAdb);

    private void SelectMode(ReceiverMode mode)
    {
        _selectedMode = mode;
        var primary = (Brush)FindResource("PrimaryBrush");
        var surface = (Brush)FindResource("SurfaceBrush");

        TabWifiUdp.Background = mode == ReceiverMode.WifiUdp ? primary : surface;
        TabWifiTcp.Background = mode == ReceiverMode.WifiTcp ? primary : surface;
        TabUsb.Background = mode == ReceiverMode.UsbAdb ? primary : surface;
    }

    private void MuteButton_Click(object sender, RoutedEventArgs e)
    {
        _engine.LocalMute = !_engine.LocalMute;
        UpdateMuteVisuals(_engine.LocalMute);
    }

    private void StartStopButton_Click(object sender, RoutedEventArgs e)
    {
        if (_engine.IsRunning)
        {
            _engine.Stop();
            return;
        }

        AutoSelectVirtualMic();
        if (_selectedDevice is not AudioDeviceItem dev)
        {
            MessageBox.Show("No audio device found.", "X Mic");
            return;
        }

        if (!dev.IsVirtualMic)
        {
            var res = MessageBox.Show(
                "Virtual Mic Driver is not installed yet, so audio would play on your Speakers.\n\nClick 'Install Virtual Mic Driver (Silent)' first, or click Yes to test on Speakers.",
                "X Mic",
                MessageBoxButton.YesNo,
                MessageBoxImage.Warning);
            if (res != MessageBoxResult.Yes) return;
        }

        int port = int.TryParse(PortBox.Text.Trim(), out int p) ? p : XMicProtocol.DefaultStreamPort;
        _engine.Start(dev.DeviceIndex, port, _selectedMode);
    }

    private void UpdateRunningUi(bool running)
    {
        var primary = (Brush)FindResource("PrimaryBrush");
        var red = (Brush)FindResource("RedBrush");
        var green = (Brush)FindResource("GreenBrush");
        var surface = (Brush)FindResource("SurfaceBrush");

        StartStopButton.Content = running ? "Stop Receiver" : "Start Receiver";
        StartStopButton.Background = running ? red : primary;

        if (!running)
        {
            StatusBadge.Background = surface;
            StatusBadgeText.Text = "OFFLINE";
            MutePulseRing.Opacity = 0;
            LevelBar.Width = 0;
            LevelDbText.Text = "Input: -96 dB";
            GateStateText.Text = "Offline";
        }
        else if (!_engine.LocalMute)
        {
            StatusBadge.Background = green;
            StatusBadgeText.Text = "LIVE";
        }

        UpdateMuteVisuals(_engine.LocalMute);
    }

    private void UpdateMuteVisuals(bool muted)
    {
        var red = (Brush)FindResource("RedBrush");
        var primary = (Brush)FindResource("PrimaryBrush");
        var green = (Brush)FindResource("GreenBrush");
        var surface = (Brush)FindResource("SurfaceBrush");

        if (muted)
        {
            MuteButton.Background = red;
            MuteIconText.Text = "MUTED";
            MuteLabelText.Text = "MUTED • Click to Unmute";
            MuteLabelText.Foreground = red;
            MutePulseRing.Opacity = 0;
            if (_engine.IsRunning)
            {
                StatusBadge.Background = red;
                StatusBadgeText.Text = "MUTED";
            }
        }
        else
        {
            MuteButton.Background = _engine.IsRunning ? primary : surface;
            MuteIconText.Text = "MIC";
            MuteLabelText.Text = "MIC LIVE • Click to Mute";
            MuteLabelText.Foreground = (Brush)FindResource("TextPrimaryBrush");
            if (_engine.IsRunning)
            {
                StatusBadge.Background = green;
                StatusBadgeText.Text = "LIVE";
            }
        }
    }

    private void UpdateMeter(float db, bool gateOpen, bool muted)
    {
        double norm = Math.Clamp((db + 60.0) / 60.0, 0.0, 1.0);
        double maxWidth = ((FrameworkElement)LevelBar.Parent).ActualWidth;
        if (maxWidth > 0)
        {
            var anim = new DoubleAnimation(maxWidth * norm, TimeSpan.FromMilliseconds(75))
            {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
            };
            LevelBar.BeginAnimation(WidthProperty, anim);
        }

        MutePulseRing.Opacity = (!muted && gateOpen) ? 0.85 : 0.0;
        double targetScale = (!muted && gateOpen) ? (1.0 + norm * 0.16) : 1.0;
        PulseScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(targetScale, TimeSpan.FromMilliseconds(90)));
        PulseScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(targetScale, TimeSpan.FromMilliseconds(90)));

        var brush = muted
            ? (Brush)FindResource("RedBrush")
            : gateOpen
                ? (Brush)FindResource("GreenBrush")
                : (Brush)FindResource("AmberBrush");

        LevelBar.Background = brush;
        LevelDbText.Text = $"Input: {db:F0} dB";
        GateStateText.Text = muted ? "Muted" : gateOpen ? "Gate Open" : "Gate Closed";
        GateStateText.Foreground = brush;
    }
}
