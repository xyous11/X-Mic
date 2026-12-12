using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Input;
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
    private bool _settingsOpen;
    private bool _isDraggingSlider;
    private double _sliderPct = 85.0;
    private bool _isLive;

    private int _fpsFrames;
    private DateTime _fpsLast = DateTime.UtcNow;

    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized += (_, _) => EnableDarkTitleBar();
        Loaded += (_, _) =>
        {
            UpdateSliderVisual(_sliderPct);
            AutoSelectVirtualMic();
            StartDotPulse();
        };

        CompositionTarget.Rendering += OnCompositionRendering;

        _engine.StatusChanged += status => Dispatcher.Invoke(() => StatusText.Text = status);
        _engine.RunningChanged += running => Dispatcher.Invoke(() => UpdateLiveState(running));
        _engine.TelemetryUpdated += (db, gateOpen, muted, _) => Dispatcher.Invoke(() => UpdateVu(db, gateOpen, muted));

        Closed += (_, _) =>
        {
            CompositionTarget.Rendering -= OnCompositionRendering;
            _engine.Dispose();
        };
    }

    private void OnCompositionRendering(object? sender, EventArgs e)
    {
        _fpsFrames++;
        var now = DateTime.UtcNow;
        var elapsed = (now - _fpsLast).TotalMilliseconds;
        if (elapsed >= 1000)
        {
            FpsText.Text = $"{Math.Round(_fpsFrames * 1000.0 / elapsed)} FPS";
            _fpsFrames = 0;
            _fpsLast = now;
        }
    }

    private void EnableDarkTitleBar()
    {
        try
        {
            var hwnd = new WindowInteropHelper(this).Handle;
            int dark = 1;
            DwmSetWindowAttribute(hwnd, 20, ref dark, sizeof(int));
        }
        catch { }
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

    private void StartDotPulse()
    {
        var anim = new DoubleAnimation(1.0, 0.78, TimeSpan.FromSeconds(1.0))
        {
            AutoReverse = true,
            RepeatBehavior = RepeatBehavior.Forever,
            EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut }
        };
        DotScale.BeginAnimation(ScaleTransform.ScaleXProperty, anim);
        DotScale.BeginAnimation(ScaleTransform.ScaleYProperty, anim);
    }

    private void AutoSelectVirtualMic()
    {
        var devices = AudioReceiverEngine.GetOutputDevices();
        _selectedDevice = devices.Cast<AudioDeviceItem?>().FirstOrDefault(d => d!.Value.Name.Contains("CABLE Input", StringComparison.OrdinalIgnoreCase))
                          ?? devices.Cast<AudioDeviceItem?>().FirstOrDefault(d => d!.Value.IsVirtualMic)
                          ?? devices.Cast<AudioDeviceItem?>().FirstOrDefault();

        bool driverReady = _selectedDevice is { IsVirtualMic: true };
        DriverPillText.Text = driverReady ? "Virtual Mic Ready" : "Driver Needed";
        DriverPillText.Foreground = new SolidColorBrush(driverReady ? Color.FromRgb(125, 255, 176) : Color.FromRgb(251, 191, 36));
        BtnInstallDriver.Visibility = driverReady ? Visibility.Collapsed : Visibility.Visible;
    }

    private void BtnConnect_Click(object sender, RoutedEventArgs e)
    {
        AutoSelectVirtualMic();
        if (_selectedDevice is not AudioDeviceItem dev)
        {
            MessageBox.Show("No audio device found.", "X Mic");
            return;
        }

        if (!dev.IsVirtualMic)
        {
            var res = MessageBox.Show(
                "Virtual Mic Driver is not installed yet, so audio would play on your Speakers.\n\nOpen Settings (+) to install it silently, or click Yes to test on Speakers.",
                "X Mic",
                MessageBoxButton.YesNo,
                MessageBoxImage.Warning);
            if (res != MessageBoxResult.Yes) return;
        }

        int port = int.TryParse(PortBox.Text.Trim(), out int p) ? p : XMicProtocol.DefaultStreamPort;
        _engine.Start(dev.DeviceId, port, _selectedMode);
    }

    private void BtnDisconnect_Click(object sender, RoutedEventArgs e) => _engine.Stop();

    private void ToggleStudio_Changed(object sender, RoutedEventArgs e)
    {
        if (ToggleNoisy != null && ToggleStudio.IsChecked == true && ToggleNoisy.IsChecked == true)
            ToggleNoisy.IsChecked = false;
    }

    private void ToggleNoisy_Changed(object sender, RoutedEventArgs e)
    {
        if (ToggleStudio != null && ToggleNoisy.IsChecked == true && ToggleStudio.IsChecked == true)
            ToggleStudio.IsChecked = false;
    }

    private void ToggleDark_Changed(object sender, RoutedEventArgs e)
    {
        if (DarkOverlay == null) return;
        bool dark = ToggleDark.IsChecked == true;
        DarkOverlay.Background = new SolidColorBrush(dark ? Color.FromArgb(140, 4, 8, 16) : Color.FromArgb(40, 4, 14, 36));
    }

    private void ToggleFps_Changed(object sender, RoutedEventArgs e)
    {
        if (FpsText != null)
            FpsText.Visibility = ToggleFps.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
    }

    private void MuteBtn_Click(object sender, RoutedEventArgs e)
    {
        _engine.LocalMute = !_engine.LocalMute;
        UpdateMuteVisuals();
    }

    private void UpdateMuteVisuals()
    {
        bool muted = _engine.LocalMute;
        MuteBtnText.Text = muted ? "MUTE" : "ON";
        MuteBtnText.Foreground = new SolidColorBrush(muted ? Color.FromRgb(255, 123, 123) : Colors.White);
        SliderFill.Opacity = muted ? 0.35 : 1.0;
        UpdateStatusDotColor();
    }

    private void UpdateLiveState(bool running)
    {
        _isLive = running;
        BtnConnect.Content = running ? "Connected" : "Connect";
        BtnConnect.Background = (Brush)FindResource(running ? "LiveGlassBrush" : "PrimaryGlassBrush");
        if (!running)
        {
            VuFill.Width = 0;
        }
        UpdateStatusDotColor();
    }

    private void UpdateStatusDotColor()
    {
        Color c = _engine.LocalMute
            ? Color.FromRgb(255, 123, 123)
            : _isLive
                ? Color.FromRgb(125, 255, 176)
                : Color.FromRgb(148, 163, 184);
        StatusDot.Fill = new SolidColorBrush(c);
    }

    private void UpdateVu(float db, bool gateOpen, bool muted)
    {
        double norm = Math.Clamp((db + 60.0) / 60.0, 0.0, 1.0);
        double maxW = ((FrameworkElement)VuFill.Parent).ActualWidth;
        if (maxW > 0)
        {
            VuFill.Width = maxW * norm;
        }
        VuFill.Background = new SolidColorBrush(muted
            ? Color.FromRgb(255, 123, 123)
            : gateOpen ? Color.FromRgb(125, 255, 176) : Color.FromArgb(100, 255, 255, 255));
    }

    // Glossy White Pill Slider Drag Handling
    private void Slider_MouseDown(object sender, MouseButtonEventArgs e)
    {
        _isDraggingSlider = true;
        SliderTrackHost.CaptureMouse();
        UpdateSliderFromPoint(e.GetPosition(SliderTrack).X);
    }

    private void Slider_MouseMove(object sender, MouseEventArgs e)
    {
        if (_isDraggingSlider)
            UpdateSliderFromPoint(e.GetPosition(SliderTrack).X);
    }

    private void Slider_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (_isDraggingSlider)
        {
            _isDraggingSlider = false;
            SliderTrackHost.ReleaseMouseCapture();
        }
    }

    private void UpdateSliderFromPoint(double x)
    {
        double w = SliderTrack.ActualWidth;
        if (w <= 0) return;
        double pct = Math.Clamp((x / w) * 100.0, 0.0, 100.0);
        _sliderPct = pct;
        UpdateSliderVisual(pct);
        _engine.OutputGain = (float)Math.Clamp(pct / 65.0, 0.0, 2.5);
    }

    private void UpdateSliderVisual(double pct)
    {
        double w = SliderTrack.ActualWidth > 0 ? SliderTrack.ActualWidth : 350;
        SliderFill.Width = Math.Max(0, w * (pct / 100.0));
        SliderValText.Text = $"{Math.Round(pct)}%";
        SliderMicIcon.Stroke = new SolidColorBrush(pct > 12 ? Color.FromArgb(195, 20, 20, 30) : Color.FromArgb(220, 255, 255, 255));
    }

    // Settings Panel Slide & Rotating FAB (+ -> x)
    private void FabBtn_Click(object sender, RoutedEventArgs e) => SetSettingsOpen(!_settingsOpen);
    private void BackBtn_Click(object sender, RoutedEventArgs e) => SetSettingsOpen(false);

    private void SetSettingsOpen(bool open)
    {
        _settingsOpen = open;
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        var dur = TimeSpan.FromMilliseconds(480);

        MainPanel.IsHitTestVisible = !open;
        SettingsPanel.IsHitTestVisible = open;

        MainPanelX.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(open ? -90 : 0, dur) { EasingFunction = ease });
        MainPanelScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(open ? 0.94 : 1.0, dur) { EasingFunction = ease });
        MainPanelScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(open ? 0.94 : 1.0, dur) { EasingFunction = ease });
        MainPanel.BeginAnimation(OpacityProperty, new DoubleAnimation(open ? 0 : 1, TimeSpan.FromMilliseconds(300)));

        SettingsPanelX.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(open ? 0 : 90, dur) { EasingFunction = ease });
        SettingsPanelScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(open ? 1.0 : 0.94, dur) { EasingFunction = ease });
        SettingsPanelScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(open ? 1.0 : 0.94, dur) { EasingFunction = ease });
        SettingsPanel.BeginAnimation(OpacityProperty, new DoubleAnimation(open ? 1 : 0, TimeSpan.FromMilliseconds(300)));

        FabRotate.BeginAnimation(RotateTransform.AngleProperty, new DoubleAnimation(open ? 135 : 0, TimeSpan.FromMilliseconds(450))
        {
            EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.45 }
        });
    }

    private void SegWifiUdp_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.WifiUdp);
    private void SegWifiTcp_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.WifiTcp);
    private void SegUsb_Click(object sender, RoutedEventArgs e) => SelectMode(ReceiverMode.UsbAdb);

    private void SelectMode(ReceiverMode mode)
    {
        _selectedMode = mode;
        var active = new SolidColorBrush(Color.FromArgb(190, 110, 155, 255));
        var idle = new SolidColorBrush(Color.FromArgb(30, 255, 255, 255));
        SegWifiUdp.Background = mode == ReceiverMode.WifiUdp ? active : idle;
        SegWifiTcp.Background = mode == ReceiverMode.WifiTcp ? active : idle;
        SegUsb.Background = mode == ReceiverMode.UsbAdb ? active : idle;
    }

    private async void BtnInstallDriver_Click(object sender, RoutedEventArgs e)
    {
        BtnInstallDriver.IsEnabled = false;
        BtnInstallDriver.Content = "Installing Silently...";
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
            BtnInstallDriver.IsEnabled = true;
            BtnInstallDriver.Content = "Install Virtual Mic Driver";
        }
    }

    public static async Task RunVbCableSetupAsync(bool uninstall)
    {
        if (!uninstall && AudioReceiverEngine.GetOutputDevices().Any(d => d.IsVirtualMic))
        {
            return;
        }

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
            WindowsAudioEndpointHelper.RestorePlaybackDevice(previousPlaybackId);
        }
    }
}
