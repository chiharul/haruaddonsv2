package hauraddon.module.thorn;

/**
 * Singleton flag checked by the Mouse and Keyboard mixins.
 * When locked, all player-sourced input is suppressed.
 * Thorn Steps bypass this because they call game methods directly.
 */
public final class InputLock {
    public static final InputLock INSTANCE = new InputLock();
    private InputLock() {}

    private volatile boolean locked = false;

    public void lock()            { locked = true;  }
    public void unlock()          { locked = false; }
    public boolean isLocked()     { return locked;  }
}