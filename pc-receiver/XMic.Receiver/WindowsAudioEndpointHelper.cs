using System.Runtime.InteropServices;
using NAudio.CoreAudioApi;

namespace XMic.Receiver;

/// <summary>
/// Saves and restores the user's default Windows playback device (Speakers/Headphones)
/// so installing VB-Cable never hijacks the user's Sound Output.
/// </summary>
internal static class WindowsAudioEndpointHelper
{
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
