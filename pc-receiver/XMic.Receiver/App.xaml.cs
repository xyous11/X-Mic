using System.Windows;

namespace XMic.Receiver;

public partial class App : Application
{
    protected override async void OnStartup(StartupEventArgs e)
    {
        if (e.Args.Contains("--install-driver", StringComparer.OrdinalIgnoreCase))
        {
            try
            {
                await XMic.Receiver.MainWindow.RunVbCableSetupAsync(uninstall: false);
            }
            catch
            {
                // Ignore if user cancelled UAC
            }
            Shutdown(0);
            return;
        }

        if (e.Args.Contains("--uninstall-driver", StringComparer.OrdinalIgnoreCase))
        {
            try
            {
                await XMic.Receiver.MainWindow.RunVbCableSetupAsync(uninstall: true);
            }
            catch
            {
                // Ignore if user cancelled UAC
            }
            Shutdown(0);
            return;
        }

        base.OnStartup(e);
    }
}
