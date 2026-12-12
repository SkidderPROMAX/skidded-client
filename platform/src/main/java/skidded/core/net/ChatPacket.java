package skidded.core.net;

/** Une ligne de chat reçue (INBOUND dans un PacketEvent), réduite à son texte brut sans mise en forme. */
public final class ChatPacket {
    public final String text;

    public ChatPacket(String text) {
        if (text == null) throw new IllegalArgumentException("texte requis");
        this.text = text;
    }
}
