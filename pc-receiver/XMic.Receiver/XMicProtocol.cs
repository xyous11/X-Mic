using System.Buffers.Binary;
using System.Text.Json;

namespace XMic.Receiver;

public readonly record struct XMicFrame(
    byte Version,
    bool IsMuted,
    bool GateOpen,
    int SampleRateHz,
    uint Sequence,
    float LevelDb,
    ReadOnlyMemory<byte> PcmPayload
);

public static class XMicProtocol
{
    public const int DefaultStreamPort = 5155;
    public const int DiscoveryPort = 5156;
    public const int ControlPort = 5157;
    public const int HeaderSize = 16;
    public const byte ProtocolVersion = 1;

    public const byte FlagMuted = 1 << 0;
    public const byte FlagGateOpen = 1 << 1;

    public static bool TryParseFrame(ReadOnlySpan<byte> buffer, out XMicFrame frame, out int bytesConsumed)
    {
        frame = default;
        bytesConsumed = 0;

        if (buffer.Length < HeaderSize)
            return false;

        if (buffer[0] != (byte)'X' || buffer[1] != (byte)'M' || buffer[2] != (byte)'I' || buffer[3] != (byte)'C')
            return false;

        byte version = buffer[4];
        if (version != ProtocolVersion)
            return false;

        byte flags = buffer[5];
        bool isMuted = (flags & FlagMuted) != 0;
        bool gateOpen = (flags & FlagGateOpen) != 0;

        ushort sampleRateDiv10 = BinaryPrimitives.ReadUInt16LittleEndian(buffer.Slice(6, 2));
        uint sequence = BinaryPrimitives.ReadUInt32LittleEndian(buffer.Slice(8, 4));
        short levelDbScaled = BinaryPrimitives.ReadInt16LittleEndian(buffer.Slice(12, 2));
        ushort payloadLen = BinaryPrimitives.ReadUInt16LittleEndian(buffer.Slice(14, 2));

        if (buffer.Length < HeaderSize + payloadLen)
            return false;

        bytesConsumed = HeaderSize + payloadLen;
        byte[] payload = buffer.Slice(HeaderSize, payloadLen).ToArray();

        frame = new XMicFrame(
            Version: version,
            IsMuted: isMuted,
            GateOpen: gateOpen,
            SampleRateHz: sampleRateDiv10 * 10,
            Sequence: sequence,
            LevelDb: levelDbScaled / 100f,
            PcmPayload: payload
        );

        return true;
    }

    public static string BuildDiscoveryBeacon(string deviceName, int port = DefaultStreamPort, int sampleRate = 48000)
    {
        return JsonSerializer.Serialize(new
        {
            app = "xmic",
            version = 1,
            role = "receiver",
            deviceName,
            port,
            sampleRate,
            channels = 1
        });
    }
}
