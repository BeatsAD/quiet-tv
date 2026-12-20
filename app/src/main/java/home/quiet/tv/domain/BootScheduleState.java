package home.quiet.tv.domain;

/**
 * Pure state machine governing startup app launch scheduling on the TV home screen:
 * waiting for first frame readiness, waiting for network connectivity, settling briefly
 * after connection, and dispatching or cancelling cleanly without Android dependencies.
 */
public final class BootScheduleState {
    public enum Phase {
        IDLE,
        WAITING_READY,
        WAITING_NETWORK,
        SETTLING
    }

    public enum Action {
        NONE,
        SCHEDULE_READY_FALLBACK,
        WAIT_NETWORK,
        START_SETTLE,
        DISPATCH_NOW
    }

    public static final class TickResult {
        public final Action action;
        public final String target;
        public final boolean reboot;
        public final long wakeGeneration;
        public final String reason;

        TickResult(Action action, String target, boolean reboot, long wakeGeneration, String reason) {
            this.action = action;
            this.target = target;
            this.reboot = reboot;
            this.wakeGeneration = wakeGeneration;
            this.reason = reason;
        }
    }

    private Phase phase = Phase.IDLE;
    private String target = "";
    private String label = "";
    private boolean reboot;
    private long wakeGeneration;

    public Phase phase() { return phase; }
    public String target() { return target; }
    public String label() { return label; }
    public boolean reboot() { return reboot; }
    public long wakeGeneration() { return wakeGeneration; }

    public boolean isScheduled() {
        return phase != Phase.IDLE;
    }

    public boolean hasPendingTarget() {
        return phase == Phase.WAITING_NETWORK || phase == Phase.SETTLING;
    }

    public boolean isTargetMismatch(boolean appBootEnabled, String currentTarget) {
        return hasPendingTarget() && (!appBootEnabled || !target.equals(currentTarget));
    }

    /**
     * Checks whether the home screen has drawn its first frame before starting the boot schedule.
     * Returns {@link Action#SCHEDULE_READY_FALLBACK} the first time readiness is missing;
     * returns {@link Action#NONE} once ready or if the fallback timer is already armed.
     */
    public Action onCheckReady(boolean homeReadyDrawn, boolean readyElapsed) {
        if (!homeReadyDrawn && !readyElapsed) {
            if (phase == Phase.WAITING_READY) return Action.NONE;
            phase = Phase.WAITING_READY;
            return Action.SCHEDULE_READY_FALLBACK;
        }
        if (phase == Phase.WAITING_READY) phase = Phase.IDLE;
        return Action.NONE;
    }

    /**
     * Starts scheduling for {@code target}. If {@code networkReady} is true, resets to IDLE
     * and returns {@link Action#DISPATCH_NOW}; otherwise enters {@link Phase#WAITING_NETWORK}.
     */
    public Action startSchedule(String target, String label, boolean reboot, long wakeGeneration, boolean networkReady) {
        this.target = target == null ? "" : target;
        this.label = label == null ? "" : label;
        this.reboot = reboot;
        this.wakeGeneration = wakeGeneration;
        if (networkReady) {
            resetFields();
            return Action.DISPATCH_NOW;
        }
        phase = Phase.WAITING_NETWORK;
        return Action.WAIT_NETWORK;
    }

    /** Transitions from {@link Phase#WAITING_NETWORK} to {@link Phase#SETTLING}. */
    public Action onNetworkAvailable() {
        if (phase != Phase.WAITING_NETWORK) return Action.NONE;
        phase = Phase.SETTLING;
        return Action.START_SETTLE;
    }

    /**
     * Evaluates the scheduled timer tick.
     * Always clears the state when a pending target completes or can no longer dispatch.
     */
    public TickResult onTick(boolean canDispatch) {
        if (!hasPendingTarget()) return new TickResult(Action.NONE, "", false, 0L, "");
        String currentTarget = target;
        boolean currentReboot = reboot;
        long currentWake = wakeGeneration;
        String reason = phase == Phase.SETTLING ? "network_settled" : "network_timeout";
        resetFields();
        if (!canDispatch) return new TickResult(Action.NONE, "", false, 0L, "");
        return new TickResult(Action.DISPATCH_NOW, currentTarget, currentReboot, currentWake, reason);
    }

    /**
     * Clears any active schedule.
     *
     * @return {@code true} if a pending target existed and UI progress feedback should be hidden.
     */
    public boolean clear() {
        boolean hadPending = hasPendingTarget();
        resetFields();
        return hadPending;
    }

    private void resetFields() {
        phase = Phase.IDLE;
        target = "";
        label = "";
        reboot = false;
        wakeGeneration = 0L;
    }
}
