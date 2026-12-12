using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.Http;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace XMic.Receiver;

public partial class MainWindow : Window
{
    private const string VbCableZipUrl = "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack43.zip";
    private readonly AudioReceiverEngine _engine = new();
    private ReceiverMode _selectedMode = ReceiverMode.WifiUdp;
    private List<AudioDeviceItem> _devices = [];

    public MainWindow()
    {
        InitializeComponent();
        LoadDevices();

        _engine.StatusChanged += status => Dispatcher.Invoke(() => StatusText.Text = status);
        _engine.RunningChanged += running => Dispatcher.Invoke(() => UpdateRunningUi(running));
        _engine.TelemetryUpdated += (db, gateOpen, muted, _) => Dispatcher.Invoke(() => UpdateMeter(db, gateOpen, muted));

        Closed += (_, _) => _engine.Dispose();
    }

    private void LoadDevices()
    {
        _devices = AudioReceiverEngine.GetOutputDevices();
        DeviceCombo.ItemsSource = _devices;

        int virtualIdx = _devices.FindIndex(d => d.IsVirtualMic);
        if (virtualIdx >= 0)
        {
            DeviceCombo.SelectedIndex = virtualIdx;
            NoVirtualMicBanner.Visibility = Visibility.Collapsed;
            UninstallDriverBtn.Visibility = Visibility.Visible;
        }
        else if (_devices.Count > 0)
        {
            DeviceCombo.SelectedIndex = 0;
            NoVirtualMicBanner.Visibility = Visibility.Visible;
            UninstallDriverBtn.Visibility = Visibility.Collapsed;
        }
    }

    private void RefreshDevices_Click(object sender, RoutedEventArgs e) => LoadDevices();

    private void DeviceCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (DeviceCombo.SelectedItem is AudioDeviceItem dev)
        {
            NoVirtualMicBanner.Visibility = dev.IsVirtualMic ? Visibility.Collapsed : Visibility.Visible;
            UninstallDriverBtn.Visibility = dev.IsVirtualMic ? Visibility.Visible : Visibility.Collapsed;
        }
    }

    private async void InstallVbCable_Click(object sender, RoutedEventArgs e)
    {
        InstallDriverBtn.IsEnabled = false;
        InstallDriverBtn.Content = "Downloading Virtual Mic Driver...";
        try
        {
            await RunVbCableSetupAsync(uninstall: false);
            LoadDevices();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Auto-install failed: {ex.Message}\nOpening download page instead.", "X Mic");
            Process.Start(new ProcessStartInfo("https://vb-audio.com/Cable/") { UseShellExecute = true });
        }
        finally
        {
            InstallDriverBtn.IsEnabled = true;
            InstallDriverBtn.Content = "Auto-Install Virtual Mic Driver (1-Click)";
        }
    }

    private async void UninstallVbCable_Click(object sender, RoutedEventArgs e)
    {
        UninstallDriverBtn.IsEnabled = false;
        try
        {
            await RunVbCableSetupAsync(uninstall: true);
            LoadDevices();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Could not launch uninstaller: {ex.Message}", "X Mic");
        }
        finally
        {
            UninstallDriverBtn.IsEnabled = true;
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
            Arguments = uninstall ? "-u" : "-i"
        };
        using var proc = Process.Start(psi);
        if (proc != null)
        {
            await proc.WaitForExitAsync();
        }

        if (!uninstall)
        {
            // Give Windows Audio Endpoint Builder a moment to register the new device, then rename & restore speakers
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

        if (DeviceCombo.SelectedItem is not AudioDeviceItem dev)
        {
            MessageBox.Show("No audio output device selected.", "X Mic");
            return;
        }

        if (!dev.IsVirtualMic)
        {
            var res = MessageBox.Show(
                "You selected a Speaker device instead of a Virtual Microphone (VB-Cable).\n\nThis means you WILL hear your own voice on your speakers.\n\nContinue anyway?",
                "X Mic — Speaker Monitor Warning",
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
            LevelBar.Width = maxWidth * norm;
        }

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
