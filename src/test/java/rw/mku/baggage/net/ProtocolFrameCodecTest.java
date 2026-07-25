package rw.mku.baggage.net;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import rw.mku.baggage.net.protocol.ErrorCode;
import rw.mku.baggage.net.protocol.FrameCodec;
import rw.mku.baggage.net.protocol.Message;
import rw.mku.baggage.net.protocol.MessageType;
import rw.mku.baggage.net.protocol.ProtocolException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TCP Framing & Protocol Framing Codec Tests")
class ProtocolFrameCodecTest {

    private final FrameCodec codec = new FrameCodec(64 * 1024);

    @Test
    @DisplayName("Encodes and decodes valid UTF-8 frames accurately")
    void testEncodeDecodeFrame() throws Exception {
        Message message = Message.of(MessageType.SCAN, "req-1001")
                .header("tag", "0731402118")
                .header("scan-type", "LBN")
                .header("location", "RAMP-01")
                .build();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        codec.write(out, message);

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        DataInputStream dataIn = new DataInputStream(in);

        Message decoded = codec.read(dataIn);

        assertEquals(MessageType.SCAN, decoded.type());
        assertEquals("req-1001", decoded.requestId());
        assertEquals("0731402118", decoded.header("tag").orElse(""));
        assertEquals("LBN", decoded.header("scan-type").orElse(""));
    }

    @Test
    @DisplayName("Rejects non-positive frame length")
    void testNonPositiveFrameLength() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(0); // 0 length frame

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        DataInputStream dataIn = new DataInputStream(in);

        ProtocolException ex = assertThrows(ProtocolException.class, () -> codec.read(dataIn));
        assertEquals(ErrorCode.BAD_FRAME, ex.errorCode());
    }

    @Test
    @DisplayName("Rejects oversized payload declaring length > maxFrameBytes")
    void testOversizedFrame() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(128 * 1024); // Declares 128KB, max limit is 64KB

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        DataInputStream dataIn = new DataInputStream(in);

        ProtocolException ex = assertThrows(ProtocolException.class, () -> codec.read(dataIn));
        assertEquals(ErrorCode.FRAME_TOO_LARGE, ex.errorCode());
    }
}
