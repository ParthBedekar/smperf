package com.pvb.smperf.model;

import com.pvb.smperf.engine.EngineEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Splits the speedup of N threads over the baseline into four factors:
 *
 *   speedup = clock x ipc x work x busy
 *
 * Uses mean wall time, because the counters and CPU times are means too.
 */
public record ScalingBreakdown(int threads, double speedup, double ideal,
                               double clock, double ipc, double work, double busy,
                               double baseGhz, double ghz) {

    /** Below this log-loss (about 5%) the shares are mostly noise. */
    private static final double MIN_LOSS = 0.05;

    public static ScalingBreakdown of(EngineEvent.Result base, EngineEvent.Result r) {
        if (!usable(base) || !usable(r)) return null;
        double baseGhz = base.cycles() / base.userMean() / 1e9;
        double ghz = r.cycles() / r.userMean() / 1e9;
        return new ScalingBreakdown(
                r.threads(),
                base.wallMean() / r.wallMean(),
                (double) r.threads() / base.threads(),
                ghz / baseGhz,
                r.ipc() / base.ipc(),
                (double) base.instructions() / r.instructions(),
                (r.userMean() / r.wallMean()) / (base.userMean() / base.wallMean()),
                baseGhz, ghz);
    }

    private static boolean usable(EngineEvent.Result r) {
        return r != null && !r.allFailed() && r.hasCounters() && r.userMean() > 0 && r.wallMean() > 0;
    }

    /** Share of the lost speedup due to one factor (log scale, so shares add to 1). */
    public double share(double factor) {
        double loss = Math.log(speedup / ideal);
        if (loss > -MIN_LOSS) return Double.NaN;
        return Math.log(factor) / loss;
    }

    /** "Busy" is compared with the ideal thread ratio: 1.0 means no extra waiting. */
    public double busyFactor() { return busy / ideal; }

    public String describe() {
        String head = String.format(Locale.ROOT, "%d threads: %.2fx of %.0fx (%.1f -> %.1f GHz)",
                threads, speedup, ideal, baseGhz, ghz);
        if (Double.isNaN(share(clock))) return head + ", too little loss to break down";
        return head + String.format(Locale.ROOT,
                "%n    lost to: clock %.0f%%, IPC %.0f%%, extra instructions %.0f%%, waiting/idle %.0f%%",
                share(clock) * 100, share(ipc) * 100, share(work) * 100, share(busyFactor()) * 100);
    }

    /** One entry per thread count after the first good one. */
    public static List<String> report(List<ConfigResult> rows) {
        List<String> out = new ArrayList<>();
        EngineEvent.Result base = null;
        for (ConfigResult row : rows) {
            if (base == null) {
                if (usable(row.stats())) base = row.stats();
                continue;
            }
            ScalingBreakdown b = of(base, row.stats());
            if (b != null) out.add(b.describe());
        }
        return out;
    }
}
