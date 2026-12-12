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
    private bool _reduceMotion;
    private bool _simpleDesign;

    private bool _isBusy;

    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized += (_, _) => EnableDarkTitleBar();
        Loaded += async (_, _) =>
        {
            UpdateSliderVisual(_sliderPct);
            StartDotPulse();
            await RefreshDevicesAsync();
        };

        _engine.StatusChanged += status => Dispatcher.BeginInvoke(() => StatusText.Text = status);
        _engine.RunningChanged += running => Dispatcher.BeginInvoke(() => UpdateLiveState(running));
        _engine.TelemetryUpdated += (db, gateOpen, muted, seq) =>
        {
            if (seq % 6 == 0)
            {
                Dispatcher.BeginInvoke(() => UpdateVu(db, gateOpen, muted));
            }
        };
        _engine.ControlSynced += (pct, mode, muted) => Dispatcher.BeginInvoke(() =>
        {
            if (pct.HasValue)
            {
                _sliderPct = Math.Clamp(pct.Value, 0.0, 100.0);
                UpdateSliderVisual(_sliderPct);
                _engine.OutputGain = (float)Math.Clamp(_sliderPct / 65.0, 0.5, 2.0);
            }
            if (mode != null)
            {
                ToggleStudio.IsChecked = mode == "STUDIO_CLEAN";
                ToggleNoisy.IsChecked = mode == "NOISY_ROOM";
            }
            if (muted.HasValue)
            {
                _engine.LocalMute = muted.Value;
                UpdateMuteVisuals();
            }
        });

        Closed += (_, _) => _engine.Dispose();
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
        if (_reduceMotion)
        {
            DotScale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
            DotScale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
            DotScale.ScaleX = 1.0;
            DotScale.ScaleY = 1.0;
            return;
        }
        var anim = new DoubleAnimation(1.0, 0.78, TimeSpan.FromSeconds(1.0))
        {
            AutoReverse = true,
            RepeatBehavior = RepeatBehavior.Forever,
            EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut }
        };
        DotScale.BeginAnimation(ScaleTransform.ScaleXProperty, anim);
        DotScale.BeginAnimation(ScaleTransform.ScaleYProperty, anim);
    }

    private async Task RefreshDevicesAsync()
    {
        var selected = await Task.Run(() =>
        {
            var devices = AudioReceiverEngine.GetOutputDevices();
            return devices.Cast<AudioDeviceItem?>().FirstOrDefault(d => d!.Value.Name.Contains("CABLE Input", StringComparison.OrdinalIgnoreCase))
                   ?? devices.Cast<AudioDeviceItem?>().FirstOrDefault(d => d!.Value.IsVirtualMic)
                   ?? devices.Cast<AudioDeviceItem?>().FirstOrDefault();
        });
        _selectedDevice = selected;

        bool driverReady = _selectedDevice is { IsVirtualMic: true };
        DriverPillText.Text = driverReady ? "Virtual Mic Ready" : "Driver Needed";
        DriverPillText.Foreground = new SolidColorBrush(driverReady ? Color.FromRgb(125, 255, 176) : Color.FromRgb(251, 191, 36));
        BtnInstallDriver.Visibility = driverReady ? Visibility.Collapsed : Visibility.Visible;
    }

    private async void BtnPower_Click(object sender, RoutedEventArgs e)
    {
        if (_isBusy) return;
        _isBusy = true;
        try
        {
            if (_isLive)
            {
                await Task.Run(() => _engine.Stop());
                return;
            }

            if (_selectedDevice == null)
            {
                await RefreshDevicesAsync();
            }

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
            var mode = _selectedMode;
            await Task.Run(() => _engine.Start(dev.DeviceId, port, mode));
        }
        finally
        {
            _isBusy = false;
        }
    }

    private void ToggleStudio_Changed(object sender, RoutedEventArgs e)
    {
        if (ToggleNoisy != null && ToggleStudio.IsChecked == true && ToggleNoisy.IsChecked == true)
            ToggleNoisy.IsChecked = false;
        UpdateNoiseMode();
    }

    private void ToggleNoisy_Changed(object sender, RoutedEventArgs e)
    {
        if (ToggleStudio != null && ToggleNoisy.IsChecked == true && ToggleStudio.IsChecked == true)
            ToggleStudio.IsChecked = false;
        UpdateNoiseMode();
    }

    private void UpdateNoiseMode()
    {
        if (ToggleStudio?.IsChecked == true)
            _engine.NoiseMode = NoiseMode.Studio;
        else if (ToggleNoisy?.IsChecked == true)
            _engine.NoiseMode = NoiseMode.Noisy;
        else
            _engine.NoiseMode = NoiseMode.Off;
        _engine.SendControlSync(_sliderPct, _engine.NoiseMode, _engine.LocalMute);
    }

    private void ToggleReduceMotion_Changed(object sender, RoutedEventArgs e)
    {
        _reduceMotion = ToggleReduceMotion.IsChecked == true;
        StartDotPulse();
    }

    private void ToggleSimpleDesign_Changed(object sender, RoutedEventArgs e)
    {
        _simpleDesign = ToggleSimpleDesign.IsChecked == true;
        BottomGlow.Visibility = _simpleDesign ? Visibility.Collapsed : Visibility.Visible;

        if (_simpleDesign)
        {
            var flatBg = new SolidColorBrush(Color.FromRgb(18, 22, 32));
            var flatRim = new SolidColorBrush(Color.FromRgb(42, 49, 66));
            MainGlassSurface.Background = flatBg;
            MainGlassSurface.BorderBrush = flatRim;
            SettingsGlassSurface.Background = flatBg;
            SettingsGlassSurface.BorderBrush = flatRim;
            MiniPill.Background = flatBg;
            MiniPill.BorderBrush = flatRim;
        }
        else
        {
            var glassBg = new LinearGradientBrush(
                Color.FromArgb(50, 255, 255, 255),
                Color.FromArgb(34, 255, 255, 255),
                90);
            var glassRim = new LinearGradientBrush(
                Color.FromArgb(120, 255, 255, 255),
                Color.FromArgb(72, 255, 255, 255),
                45);
            MainGlassSurface.Background = glassBg;
            MainGlassSurface.BorderBrush = glassRim;
            SettingsGlassSurface.Background = glassBg;
            SettingsGlassSurface.BorderBrush = glassRim;
            MiniPill.Background = glassBg;
            MiniPill.BorderBrush = new SolidColorBrush(Color.FromArgb(72, 255, 255, 255));
        }
    }

    private void MuteBtn_Click(object sender, RoutedEventArgs e)
    {
        _engine.LocalMute = !_engine.LocalMute;
        UpdateMuteVisuals();
        _engine.SendControlSync(_sliderPct, _engine.NoiseMode, _engine.LocalMute);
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
        BtnPower.Content = running ? "Turn Mic Off" : "Turn Mic On";
        BtnPower.Background = (Brush)FindResource(running ? "PowerOnGlassBrush" : "PowerOffGlassBrush");
        BtnPower.BorderBrush = new SolidColorBrush(running
            ? Color.FromArgb(150, 134, 239, 172)
            : Color.FromArgb(150, 252, 165, 165));

        if (!running)
        {
            StatusText.Text = "Mic Off";
            VuFill.Width = 0;
        }

        AnimateBottomGlow(running);
        UpdateStatusDotColor();
    }

    private void AnimateBottomGlow(bool micOn)
    {
        var dur = _reduceMotion ? TimeSpan.Zero : TimeSpan.FromMilliseconds(550);
        Color core = micOn ? Color.FromArgb(204, 34, 197, 94) : Color.FromArgb(204, 239, 68, 68);
        Color mid = micOn ? Color.FromArgb(102, 34, 197, 94) : Color.FromArgb(102, 239, 68, 68);
        Color soft = micOn ? Color.FromArgb(31, 34, 197, 94) : Color.FromArgb(31, 239, 68, 68);
        Color edge = micOn ? Color.FromArgb(0, 34, 197, 94) : Color.FromArgb(0, 239, 68, 68);

        GlowCoreStop.BeginAnimation(GradientStop.ColorProperty, new ColorAnimation(core, dur));
        GlowMidStop.BeginAnimation(GradientStop.ColorProperty, new ColorAnimation(mid, dur));
        GlowSoftStop.BeginAnimation(GradientStop.ColorProperty, new ColorAnimation(soft, dur));
        GlowEdgeStop.BeginAnimation(GradientStop.ColorProperty, new ColorAnimation(edge, dur));
    }

    private void UpdateStatusDotColor()
    {
        Color c = _engine.LocalMute
            ? Color.FromRgb(255, 123, 123)
            : _isLive
                ? Color.FromRgb(125, 255, 176)
                : Color.FromRgb(239, 68, 68);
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
        _engine.OutputGain = (float)Math.Clamp(pct / 65.0, 0.5, 2.0);
        _engine.SendControlSync(_sliderPct, _engine.NoiseMode, _engine.LocalMute);
    }

    private void UpdateSliderVisual(double pct)
    {
        double w = SliderTrack.ActualWidth > 0 ? SliderTrack.ActualWidth : 350;
        SliderFill.Width = Math.Max(0, w * (pct / 100.0));
        SliderValText.Text = $"{Math.Round(pct)}%";
        SliderMicIcon.Stroke = new SolidColorBrush(pct > 12 ? Color.FromArgb(195, 20, 20, 30) : Color.FromArgb(220, 255, 255, 255));
    }

    private void FabBtn_Click(object sender, RoutedEventArgs e) => SetSettingsOpen(!_settingsOpen);
    private void BackBtn_Click(object sender, RoutedEventArgs e) => SetSettingsOpen(false);

    private void SetSettingsOpen(bool open)
    {
        _settingsOpen = open;
        var durSlide = _reduceMotion ? TimeSpan.Zero : TimeSpan.FromMilliseconds(460);
        var durFade = _reduceMotion ? TimeSpan.Zero : TimeSpan.FromMilliseconds(260);
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };

        MainPanel.IsHitTestVisible = !open;
        SettingsPanel.IsHitTestVisible = open;

        MainPanelX.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(open ? -90 : 0, durSlide) { EasingFunction = ease });
        MainPanelScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(open ? 0.94 : 1.0, durSlide) { EasingFunction = ease });
        MainPanelScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(open ? 0.94 : 1.0, durSlide) { EasingFunction = ease });
        MainPanel.BeginAnimation(OpacityProperty, new DoubleAnimation(open ? 0 : 1, durFade));

        SettingsPanelX.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(open ? 0 : 90, durSlide) { EasingFunction = ease });
        SettingsPanelScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(open ? 1.0 : 0.94, durSlide) { EasingFunction = ease });
        SettingsPanelScale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(open ? 1.0 : 0.94, durSlide) { EasingFunction = ease });
        SettingsPanel.BeginAnimation(OpacityProperty, new DoubleAnimation(open ? 1 : 0, durFade));

        var rotDur = _reduceMotion ? TimeSpan.Zero : TimeSpan.FromMilliseconds(420);
        FabRotate.BeginAnimation(RotateTransform.AngleProperty, new DoubleAnimation(open ? 135 : 0, rotDur)
        {
            EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.4 }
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
            await RefreshDevicesAsync();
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
