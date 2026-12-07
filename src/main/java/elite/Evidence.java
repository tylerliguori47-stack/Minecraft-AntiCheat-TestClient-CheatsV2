package elite;
import java.util.*;

/** Pure Java evidence engine; sampling is once per server tick. */
public final class Evidence {
    public static final int MAX_SCORE = 100;
    public enum Kind { SPEED, FLIGHT_ASCEND, FLIGHT_HOVER, COMBAT_TIMING, KILLAURA, KILLAURA_TARGET;
        public boolean combatOnly() { return this == COMBAT_TIMING || this == KILLAURA || this == KILLAURA_TARGET; }
    }
    public record Finding(Kind kind, double score, double observed) {}
    private final EnumMap<Kind,Double> scores = new EnumMap<>(Kind.class);
    private final ArrayDeque<Double> distances = new ArrayDeque<>();
    private final ArrayDeque<Long> attackIntervals = new ArrayDeque<>();
    private int airTicks, hoverTicks, ascendTicks, sampleTicks, hoverTravelTicks;
    private long lastAttack = -1;
    private long lastAuraTick = -1, lastAuraNanos, lastAuraInterval;
    private UUID lastAuraTarget;
    private int regularIntervals;
    private final ArrayDeque<Long> targetSwitches = new ArrayDeque<>();
    private static final long AURA_WINDOW = 2_000_000_000L, AURA_TOLERANCE = 50_000_000L;

    private void resetAura() {
        lastAuraTick=-1; lastAuraNanos=lastAuraInterval=0; lastAuraTarget=null;
        regularIntervals=0; targetSwitches.clear();
        scores.put(Kind.KILLAURA,0.0); scores.put(Kind.KILLAURA_TARGET,0.0);
    }

    /** Adapted from the supplied KillAuraCheck. Only one direct hit per server tick is sampled. */
    public List<Finding> killAura(long tick, long nanos, UUID target, double threshold) {
        List<Finding> out = new ArrayList<>();
        if(lastAuraTick>=0 && tick<=lastAuraTick) return out;
        if(lastAuraTick>=0 && (nanos-lastAuraNanos<=0 || nanos-lastAuraNanos>AURA_WINDOW)) resetAura();
        if(lastAuraTick>=0) {
            long interval=nanos-lastAuraNanos;
            if(lastAuraInterval>0 && Math.abs(interval-lastAuraInterval)<=AURA_TOLERANCE) {
                if(++regularIntervals>=4) {
                    update(Kind.KILLAURA,true,4,regularIntervals,threshold,out);
                    regularIntervals=0;
                }
            } else {
                regularIntervals=0;
                update(Kind.KILLAURA,false,0,0,threshold,out);
            }
            lastAuraInterval=interval;
            while(!targetSwitches.isEmpty() && nanos-targetSwitches.peekFirst()>AURA_WINDOW) targetSwitches.removeFirst();
            if(!target.equals(lastAuraTarget)) {
                targetSwitches.addLast(nanos);
                if(targetSwitches.size()>=4) {
                    update(Kind.KILLAURA_TARGET,true,4,targetSwitches.size(),threshold,out);
                    targetSwitches.clear();
                }
            } else if(targetSwitches.isEmpty()) {
                update(Kind.KILLAURA_TARGET,false,0,0,threshold,out);
            }
        }
        lastAuraTick=tick; lastAuraNanos=nanos; lastAuraTarget=target;
        return out;
    }
    public double score(Kind k) {return scores.getOrDefault(k,0.0);}
    private void update(Kind k, boolean bad, double amount, double observed, double threshold, List<Finding> out) {
        double s = Math.max(0, Math.min(MAX_SCORE, score(k) + (bad ? amount : -0.75)));
        scores.put(k,s);
        if(bad && s >= threshold) out.add(new Finding(k,s,observed));
    }
    public void resetMotion() {
        distances.clear(); airTicks=hoverTicks=ascendTicks=sampleTicks=hoverTravelTicks=0;
        for(Kind k: List.of(Kind.SPEED,Kind.FLIGHT_ASCEND,Kind.FLIGHT_HOVER)) scores.put(k,0.0);
    }
    public void resetCombat() { attackIntervals.clear(); lastAttack=-1; scores.put(Kind.COMBAT_TIMING,0.0); resetAura(); }
    public List<Finding> motion(double dx,double dy,double dz,boolean supported,boolean exempt,double speedLimit,double threshold) {
        List<Finding> out=new ArrayList<>();
        if(exempt || !Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {resetMotion(); return out;}
        double horizontal=Math.hypot(dx,dz);
        distances.addLast(horizontal);
        if(distances.size()>40) distances.removeFirst();
        if(supported){airTicks=hoverTicks=ascendTicks=hoverTravelTicks=0;} else {
            airTicks++;
            // No movement is ambiguous: a stale position is not evidence of flight.
            if(Math.abs(dy)<0.025 && horizontal>=0.015){hoverTicks++;hoverTravelTicks++;}
            else if(Math.abs(dy)<0.025 && hoverTicks>0 && horizontal<0.015){
                // Allow at most short gaps in otherwise active horizontal movement.
                hoverTicks++;
                if(hoverTicks-hoverTravelTicks>4){hoverTicks=hoverTravelTicks=0;}
            } else {hoverTicks=hoverTravelTicks=0;}
            ascendTicks=dy>0.10?ascendTicks+1:0;
        }
        sampleTicks++;
        // Two complete one-second halves must BOTH exceed the limit; spikes alone cannot score.
        if(sampleTicks%5==0 && distances.size()==40){
            double first=0, second=0; int i=0;
            for(double d:distances){if(i++<20)first+=d;else second+=d;}
            double limit=Math.max(10.5,speedLimit);
            update(Kind.SPEED,first>limit && second>limit,2,Math.min(first,second),threshold,out);
        }
        update(Kind.FLIGHT_ASCEND,airTicks>=20 && ascendTicks>=18,1,dy,threshold,out);
        update(Kind.FLIGHT_HOVER,airTicks>=40 && hoverTicks>=35 && hoverTravelTicks>=31,1,hoverTicks,threshold,out);
        return out;
    }
    public List<Finding> attack(long tick, double threshold) {
        List<Finding> out=new ArrayList<>();
        if(lastAttack>=0) {
            long gap=tick-lastAttack;
            if(gap<=0) return out;
            if(gap>60){resetCombat();} else {
                attackIntervals.addLast(gap);
                if(attackIntervals.size()>12) attackIntervals.removeFirst();
                if(attackIntervals.size()==12){
                    double mean=attackIntervals.stream().mapToLong(Long::longValue).average().orElse(0);
                    double sd=Math.sqrt(attackIntervals.stream().mapToDouble(v->(v-mean)*(v-mean)).average().orElse(0));
                    // Timing is weak evidence only; never an automatic punishment.
                    update(Kind.COMBAT_TIMING,mean>=4 && mean<=20 && sd<=0.55,1,sd,threshold,out);
                }
            }
        }
        lastAttack=tick; return out;
    }
}
