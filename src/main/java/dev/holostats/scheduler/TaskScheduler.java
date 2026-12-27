package dev.holostats.scheduler;
// folia we love it 
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
public final class TaskScheduler {
    private final Plugin plugin;
    private final boolean folia;
    public TaskScheduler(Plugin plugin) {
        this.plugin = plugin;
        this.folia = detectFolia();
    }
    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public boolean isFolia() {
        return folia;
    }

    public CancellableHandle runGlobal(Runnable task) {
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                Method run = sched.getClass().getMethod("run", Plugin.class, Consumer.class);
                Object scheduled = run.invoke(sched, plugin, (Consumer<Object>) t -> task.run());
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTask(plugin, task);
        return bukkitTask::cancel;
    }

    public CancellableHandle runGlobalLater(Runnable task, long delayTicks) {
        long safeDelay = Math.max(1L, delayTicks);
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                Method runDelayed = sched.getClass().getMethod("runDelayed", Plugin.class, Consumer.class, long.class);
                Object scheduled = runDelayed.invoke(sched, plugin, (Consumer<Object>) t -> task.run(), safeDelay);
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTaskLater(plugin, task, safeDelay);
        return bukkitTask::cancel;
    }

    public CancellableHandle runGlobalTimer(Runnable task, long delayTicks, long periodTicks) {
        long safeDelay = Math.max(1L, delayTicks);
        long safePeriod = Math.max(1L, periodTicks);
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                Method runAtFixedRate = sched.getClass().getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);
                Object scheduled = runAtFixedRate.invoke(sched, plugin, (Consumer<Object>) t -> task.run(), safeDelay, safePeriod);
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTaskTimer(plugin, task, safeDelay, safePeriod);
        return bukkitTask::cancel;
    }

    public CancellableHandle runAsync(Runnable task) {
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
                Method runNow = sched.getClass().getMethod("runNow", Plugin.class, Consumer.class);
                Object scheduled = runNow.invoke(sched, plugin, (Consumer<Object>) t -> task.run());
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        return bukkitTask::cancel;
    }

    public CancellableHandle runAsyncTimer(Runnable task, long delayMillis, long periodMillis) {
        long safeDelay = Math.max(50L, delayMillis);
        long safePeriod = Math.max(50L, periodMillis);
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
                Method runAtFixedRate = sched.getClass().getMethod("runAtFixedRate",
                        Plugin.class, Consumer.class, long.class, long.class, TimeUnit.class);
                Object scheduled = runAtFixedRate.invoke(sched, plugin, (Consumer<Object>) t -> task.run(),
                        safeDelay, safePeriod, TimeUnit.MILLISECONDS);
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        long delayTicks = Math.max(1L, safeDelay / 50L);
        long periodTicks = Math.max(1L, safePeriod / 50L);
        var bukkitTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
        return bukkitTask::cancel;
    }

    public CancellableHandle runAtEntity(Entity entity, Runnable task) {
        if (entity == null) {
            return () -> {};
        }
        if (folia) {
            try {
                Object sched = entity.getClass().getMethod("getScheduler").invoke(entity);
                Method run = sched.getClass().getMethod("run", Plugin.class, Consumer.class, Runnable.class);
                Object scheduled = run.invoke(sched, plugin, (Consumer<Object>) t -> task.run(), null);
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTask(plugin, task);
        return bukkitTask::cancel;
    }

    public CancellableHandle runAtEntityLater(Entity entity, Runnable task, long delayTicks) {
        if (entity == null) {
            return () -> {};
        }
        long safeDelay = Math.max(1L, delayTicks);
        if (folia) {
            try {
                Object sched = entity.getClass().getMethod("getScheduler").invoke(entity);
                Method runDelayed = sched.getClass().getMethod("runDelayed", Plugin.class, Consumer.class, Runnable.class, long.class);
                Object scheduled = runDelayed.invoke(sched, plugin, (Consumer<Object>) t -> task.run(), null, safeDelay);
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTaskLater(plugin, task, safeDelay);
        return bukkitTask::cancel;
    }

    public CancellableHandle runAtLocation(Location location, Runnable task) {
        if (location == null || location.getWorld() == null) {
            return runGlobal(task);
        }
        if (folia) {
            try {
                Object sched = Bukkit.class.getMethod("getRegionScheduler").invoke(null);
                Method run = sched.getClass().getMethod("run", Plugin.class, Location.class, Consumer.class);
                Object scheduled = run.invoke(sched, plugin, location, (Consumer<Object>) t -> task.run());
                return () -> cancelReflective(scheduled);
            } catch (Throwable ignored) {
            }
        }
        var bukkitTask = Bukkit.getScheduler().runTask(plugin, task);
        return bukkitTask::cancel;
    }

    public void cancelAll() {
        if (folia) {
            try {
                Object global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                global.getClass().getMethod("cancelTasks", Plugin.class).invoke(global, plugin);
                Object async = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
                async.getClass().getMethod("cancelTasks", Plugin.class).invoke(async, plugin);
                return;
            } catch (Throwable ignored) {
            }
        }
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    private static void cancelReflective(Object scheduledTask) {
        if (scheduledTask == null) return;
        try {
            scheduledTask.getClass().getMethod("cancel").invoke(scheduledTask);
        } catch (Throwable ignored) {
        }
    }

    @FunctionalInterface
    public interface CancellableHandle {
        void cancel();
    }
}
