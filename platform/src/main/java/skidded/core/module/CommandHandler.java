package skidded.core.module;

/** Une commande du joueur (« .nom arguments »). */
public interface CommandHandler {
    void run(String[] args);
}
