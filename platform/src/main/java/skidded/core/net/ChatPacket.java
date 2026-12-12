package skidded.core.net;

/** A received chat line (INBOUND in a PacketEvent), reduced to its plain text with no formatting. */
public final class ChatPacket {
    public final String text;

    public ChatPacket(String text) {
        if (text == null) throw new IllegalArgumentException("text required");
        this.text = text;
    }
}
