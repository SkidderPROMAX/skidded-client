package skidded.core.module;

/** A player command (".name arguments"). */
public interface CommandHandler {
    void run(String[] args);
}
