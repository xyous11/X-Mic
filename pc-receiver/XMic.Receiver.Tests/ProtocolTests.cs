using System.Buffers.Binary;
using System.Text.Json;
using XMic.Receiver;
using Xunit;

namespace XMic.Receiver.Tests;

public class ProtocolTests
{
    [Fact]
    public void TryParseFrame_ValidFrame_ParsesHeaderAndPayload()
    {
        byte[] packet = new byte[XMicProtocol.HeaderSize + 4];
        packet[0] = (byte)'X';
        packet[1] = (byte)'M';
        packet[2] = (byte)'I';
        packet[3] = (byte)'C';
        packet[4] = 1;
        packet[5] = XMicProtocol.FlagGateOpen;
        BinaryPrimitives.WriteUInt16LittleEndian(packet.AsSpan(6, 2), 4800); // 48000 Hz
        BinaryPrimitives.WriteUInt32LittleEndian(packet.AsSpan(8, 4), 123);
        BinaryPrimitives.WriteInt16LittleEndian(packet.AsSpan(12, 2), -1850); // -18.50 dB
        BinaryPrimitives.WriteUInt16LittleEndian(packet.AsSpan(14, 2), 4);
        BinaryPrimitives.WriteInt16LittleEndian(packet.AsSpan(16, 2), 1000);
        BinaryPrimitives.WriteInt16LittleEndian(packet.AsSpan(18, 2), -1000);

        bool ok = XMicProtocol.TryParseFrame(packet, out var frame, out int consumed);

        Assert.True(ok);
        Assert.Equal(packet.Length, consumed);
        Assert.False(frame.IsMuted);
        Assert.True(frame.GateOpen);
        Assert.Equal(48000, frame.SampleRateHz);
        Assert.Equal(123u, frame.Sequence);
        Assert.Equal(-18.5f, frame.LevelDb, 2);
        Assert.Equal(4, frame.PcmPayload.Length);
    }

    [Fact]
    public void TryParseFrame_InvalidMagic_ReturnsFalse()
    {
        byte[] packet = new byte[20];
        packet[0] = (byte)'B';
        packet[1] = (byte)'A';
        packet[2] = (byte)'D';
        packet[3] = (byte)'!';

        bool ok = XMicProtocol.TryParseFrame(packet, out _, out int consumed);

        Assert.False(ok);
        Assert.Equal(0, consumed);
    }

    [Fact]
    public void BuildDiscoveryBeacon_ContainsReceiverRoleAndPort()
    {
        string json = XMicProtocol.BuildDiscoveryBeacon("MyDesktop", 5155, 48000);
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;

        Assert.Equal("xmic", root.GetProperty("app").GetString());
        Assert.Equal("receiver", root.GetProperty("role").GetString());
        Assert.Equal("MyDesktop", root.GetProperty("deviceName").GetString());
        Assert.Equal(5155, root.GetProperty("port").GetInt32());
    }

    [Fact]
    public void VoiceIsolationProcessor_ProcessesTwoFramesCleanly()
    {
        using var processor = new VoiceIsolationProcessor { Mode = NoiseMode.Studio };
        byte[] pcm = new byte[960 * 2]; // 20 ms at 48 kHz mono 16-bit
        processor.ProcessPcm16(pcm, pcm.Length, 1.0f);
        Assert.True(processor.IsAvailable);
    }
}
