using System.Runtime.InteropServices;
using Microsoft.Win32;
using NAudio.CoreAudioApi;

namespace XMic.Receiver;

/// <summary>
/// Saves and restores the user's default Windows playback device (Speakers/Headphones)
/// and renames the VB-Cable capture endpoint to "Microphone (X Mic Device)".
/// </summary>
internal static class WindowsAudioEndpointHelper
{
    public static void RenameVirtualMicEndpoints()
    {
        RenameInSubtree(@"SOFTWARE\Microsoft\Windows\CurrentVersion\MMDevices\Audio\Capture", "Microphone", "X Mic Device");
        RenameInSubtree(@"SOFTWARE\Microsoft\Windows\CurrentVersion\MMDevices\Audio\Render", "X Mic", "X Mic Virtual Bridge");
    }

    private static void RenameInSubtree(string basePath, string deviceDesc, string interfaceName)
    {
        try
        {
            using var baseKey = Registry.LocalMachine.OpenSubKey(basePath, writable: false);
            if (baseKey == null) return;

            foreach (string id in baseKey.GetSubKeyNames())
            {
                using var propKey = Registry.LocalMachine.OpenSubKey($@"{basePath}\{id}\Properties", writable: true);
                if (propKey == null) continue;

                const string descVal = "{a45c254e-df1c-4efd-8020-67d146a850e0},2";
                const string ifaceVal = "{b3f8fa53-0004-438e-9003-51a46e139bfc},6";
                const string friendlyVal = "{a45c254e-df1c-4efd-8020-67d146a850e0},14";

                string? curIface = propKey.GetValue(ifaceVal)?.ToString();
                string? curFriendly = propKey.GetValue(friendlyVal)?.ToString();
                if ((curIface?.Contains("VB-Audio", StringComparison.OrdinalIgnoreCase) == true) ||
                    (curFriendly?.Contains("VB-Audio", StringComparison.OrdinalIgnoreCase) == true))
                {
                    propKey.SetValue(descVal, deviceDesc, RegistryValueKind.String);
                    propKey.SetValue(ifaceVal, interfaceName, RegistryValueKind.String);
                    propKey.SetValue(friendlyVal, $"{deviceDesc} ({interfaceName})", RegistryValueKind.String);
                }
            }
        }
        catch
        {
            // Requires administrator privileges (handled during Setup / UAC)
        }
    }
    public static string? GetDefaultPlaybackDeviceId()
    {
        try
        {
            using var enumerator = new MMDeviceEnumerator();
            var device = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            return device?.ID;
        }
        catch
        {
            return null;
        }
    }

    public static void RestorePlaybackDevice(string? deviceId)
    {
        if (string.IsNullOrWhiteSpace(deviceId))
            return;

        try
        {
            var policyConfig = (IPolicyConfig)new PolicyConfigClient();
            policyConfig.SetDefaultEndpoint(deviceId, ERole.eConsole);
            policyConfig.SetDefaultEndpoint(deviceId, ERole.eMultimedia);
            policyConfig.SetDefaultEndpoint(deviceId, ERole.eCommunications);
        }
        catch
        {
            // Fallback: find a non-virtual speaker device if exact ID failed
            try
            {
                using var enumerator = new MMDeviceEnumerator();
                foreach (var dev in enumerator.EnumerateAudioEndPoints(DataFlow.Render, DeviceState.Active))
                {
                    if (!dev.FriendlyName.Contains("CABLE", StringComparison.OrdinalIgnoreCase) &&
                        !dev.FriendlyName.Contains("VoiceMeeter", StringComparison.OrdinalIgnoreCase))
                    {
                        var policyConfig = (IPolicyConfig)new PolicyConfigClient();
                        policyConfig.SetDefaultEndpoint(dev.ID, ERole.eConsole);
                        policyConfig.SetDefaultEndpoint(dev.ID, ERole.eMultimedia);
                        policyConfig.SetDefaultEndpoint(dev.ID, ERole.eCommunications);
                        break;
                    }
                }
            }
            catch
            {
                // Ignore if Windows policy COM is unavailable
            }
        }
    }

    private enum ERole
    {
        eConsole = 0,
        eMultimedia = 1,
        eCommunications = 2
    }

    [ComImport]
    [Guid("870AF99C-171D-4F9E-AF0D-E63DF40C2BC9")]
    private class PolicyConfigClient
    {
    }

    [ComImport]
    [Guid("F8679F50-850A-41CF-9C72-430F290290C8")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPolicyConfig
    {
        [PreserveSig] int GetMixFormat(string pszDeviceName, IntPtr ppFormat);
        [PreserveSig] int GetDeviceFormat(string pszDeviceName, bool bDefault, IntPtr ppFormat);
        [PreserveSig] int ResetDeviceFormat(string pszDeviceName);
        [PreserveSig] int SetDeviceFormat(string pszDeviceName, IntPtr pEndpointFormat, IntPtr MixFormat);
        [PreserveSig] int GetProcessingPeriod(string pszDeviceName, bool bDefault, IntPtr pmftDefaultPeriod, IntPtr pmftMinimumPeriod);
        [PreserveSig] int SetProcessingPeriod(string pszDeviceName, IntPtr pmftPeriod);
        [PreserveSig] int GetShareMode(string pszDeviceName, IntPtr pMode);
        [PreserveSig] int SetShareMode(string pszDeviceName, IntPtr mode);
        [PreserveSig] int GetPropertyValue(string pszDeviceName, ref PropertyKey key, IntPtr pv);
        [PreserveSig] int SetPropertyValue(string pszDeviceName, ref PropertyKey key, IntPtr pv);
        [PreserveSig] int SetDefaultEndpoint(string pszDeviceName, ERole role);
        [PreserveSig] int SetEndpointVisibility(string pszDeviceName, bool bVisible);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey
    {
        public Guid fmtid;
        public uint pid;
    }
}
