package rw.mku.baggage.net.protocol;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Length-prefixed framing over a TCP stream.
 *
 * <pre>
 * +-----------------------+-------------------------------+
 * | length: 4 bytes, BE   | payload: UTF-8, length bytes  |
 * +-----------------------+-------------------------------+
 * </pre>
 *
 * <p>TCP is a byte stream with no message boundaries: one write can arrive as three reads, and
 * three writes can arrive as one. An explicit length prefix is what makes a message boundary
 * exist at all. {@link DataInputStream#readFully} then blocks until the whole payload is present,
 * so a fragmented frame is reassembled and a coalesced pair is split, with no buffering logic of
 * our own to get wrong.</p>
 *
 * <p>Three defences apply before a single payload byte is buffered:</p>
 * <ul>
 *   <li>A declared length above the negotiated maximum is rejected outright, so a hostile client
 *       cannot ask the server to allocate a gigabyte.</li>
 *   <li>A negative or zero length is rejected: negative lengths are a classic integer-overflow
 *       probe against allocation code.</li>
 *   <li>UTF-8 is decoded strictly, so malformed byte sequences are refused rather than silently
 *       replaced with U+FFFD and stored as if valid.</li>
 * </ul>
 *
 * <p>All three are fatal to the connection. Once a length prefix is untrustworthy the stream
 * position is unknown, and continuing would parse payload bytes as the next header.</p>
 */
public final class FrameCodec {

    /** Default cap, overridable through {@code tcp.max.frame.bytes}. */
    public static final int DEFAULT_MAX_FRAME_BYTES = 64 * 1024;

    private static final int HEADER_BYTES = 4;

    private final int maxFrameBytes;

    public FrameCodec() {
        this(DEFAULT_MAX_FRAME_BYTES);
    }

    public FrameCodec(int maxFrameBytes) {
        if (maxFrameBytes < 256 || maxFrameBytes > 16 * 1024 * 1024) {
            throw new IllegalArgumentException("maxFrameBytes must be between 256 and 16777216");
        }
        this.maxFrameBytes = maxFrameBytes;
    }

    public int maxFrameBytes() {
        return maxFrameBytes;
    }

    // ------------------------------------------------------------------ write

    /**
     * Encodes and writes one frame, then flushes.
     *
     * <p>The prefix and payload are written with a single {@code write} call so a concurrent
     * writer cannot interleave between them. Callers still serialise writes per connection; this
     * only removes the window inside one frame.</p>
     */
    public void write(OutputStream out, Message message) throws IOException {
        byte[] payload = ProtocolCodec.encode(message).getBytes(StandardCharsets.UTF_8);
        if (payload.length > maxFrameBytes) {
            throw new ProtocolException(ErrorCode.FRAME_TOO_LARGE,
                    "Outgoing frame is %d bytes, the limit is %d"
                            .formatted(payload.length, maxFrameBytes), message.requestId());
        }
        byte[] frame = new byte[HEADER_BYTES + payload.length];
        frame[0] = (byte) (payload.length >>> 24);
        frame[1] = (byte) (payload.length >>> 16);
        frame[2] = (byte) (payload.length >>> 8);
        frame[3] = (byte) payload.length;
        System.arraycopy(payload, 0, frame, HEADER_BYTES, payload.length);

        out.write(frame);
        out.flush();
    }

    // ------------------------------------------------------------------ read

    /**
     * Reads exactly one frame, blocking until it is complete.
     *
     * @return the decoded message
     * @throws EOFException      when the peer closed the connection cleanly between frames
     * @throws ProtocolException for a length or encoding violation, always fatal to the connection
     */
    public Message read(DataInputStream in) throws IOException {
        int length = in.readInt();

        if (length <= 0) {
            throw new ProtocolException(ErrorCode.BAD_FRAME,
                    "Frame length %d is not positive".formatted(length));
        }
        if (length > maxFrameBytes) {
            // Refused before allocating: the point of the check is to not allocate.
            throw new ProtocolException(ErrorCode.FRAME_TOO_LARGE,
                    "Frame declares %d bytes, the negotiated limit is %d"
                            .formatted(length, maxFrameBytes));
        }

        byte[] payload = new byte[length];
        in.readFully(payload);
        return ProtocolCodec.decode(decodeUtf8Strictly(payload));
    }

    /** Wraps a socket input stream for framed reading. */
    public static DataInputStream wrap(InputStream in) {
        return new DataInputStream(new java.io.BufferedInputStream(in, 8192));
    }

    /**
     * Decodes UTF-8 with malformed and unmappable input rejected.
     *
     * <p>{@code new String(bytes, UTF_8)} would replace bad bytes with U+FFFD and carry on, which
     * turns a corrupted or deliberately malformed frame into a valid-looking message.</p>
     */
    private static String decodeUtf8Strictly(byte[] payload) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(payload))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new ProtocolException(ErrorCode.BAD_FRAME,
                    "Frame payload is not valid UTF-8");
        }
    }
}
