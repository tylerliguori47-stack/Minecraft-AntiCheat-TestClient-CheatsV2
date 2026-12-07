package elite;

import java.util.*;

/** Main-thread, session-only private list of recent high movement evidence. */
public final class SuspicionBoard {
    public record Entry(UUID id, String name, Evidence.Kind kind, double peak, long expires) {}
    private final Map<UUID, Entry> entries = new HashMap<>();
    private record Key(UUID id, Evidence.Kind kind) {}
    private record Pending(long first, long last, int samples) {}
    private final Map<Key, Pending> pending = new HashMap<>();
    private static final long CONFIRM_TICKS = 40, MAX_GAP = 10;

    public void expire(long now) {
        entries.values().removeIf(e -> e.expires() <= now);
        pending.values().removeIf(p -> now-p.last()>MAX_GAP);
    }
    public void interrupt(UUID id){pending.keySet().removeIf(k -> k.id().equals(id));}

    /** Returns true only on a new listing; repeats refresh expiration without a new listing. */
    public boolean observe(UUID id, String name, Evidence.Finding f, long now, double threshold, long lifetime) {
        if (f.kind().combatOnly() || !Double.isFinite(f.score()) || f.score() < threshold) return false;
        Key key = new Key(id,f.kind());
        Pending previous = pending.get(key);
        if(previous!=null && now<=previous.last()) return false;
        Pending next = previous==null || now-previous.last()>MAX_GAP
                ? new Pending(now,now,1) : new Pending(previous.first(),now,previous.samples()+1);
        pending.put(key,next);
        if(now-next.first()<CONFIRM_TICKS || next.samples()<5) return false;
        Entry old = entries.get(id);
        boolean fresh = old == null || old.expires() <= now;
        boolean higher = fresh || f.score() >= old.peak();
        entries.put(id, new Entry(id, name, higher ? f.kind() : old.kind(), higher ? f.score() : old.peak(), now + lifetime));
        return fresh;
    }

    public List<Entry> ranked(long now) {
        expire(now);
        return entries.values().stream().sorted(Comparator.comparingDouble(Entry::peak).reversed()
            .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id)).toList();
    }

    public Optional<UUID> dismiss(String name, long now) {
        expire(now);
        Optional<UUID> found = entries.values().stream().filter(e -> e.name().equalsIgnoreCase(name)).map(Entry::id).findFirst();
        found.ifPresent(this::clearPlayer);
        return found;
    }
    public void clearPlayer(UUID id) { entries.remove(id); interrupt(id); }
    public void clear() { entries.clear(); pending.clear(); }
}
