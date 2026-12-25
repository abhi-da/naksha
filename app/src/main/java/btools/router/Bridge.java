package btools.router;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Asks BRouter for a way and hands over what the app needs. It sits in this package because the turn hints are not public. */
public final class Bridge {
  public static final class Way {
    /** Latitude, longitude, height in metres, seconds from the start: four numbers for each point. */
    public double[] points;
    /** Index of the point, kind of turn (Valhalla's numbers) and roundabout exit: three numbers for each turn. */
    public int[] turns;
    /** Tags of the road, and of the point itself, for each point. */
    public String[] way, node;
    public int meters;
  }

  /** Returns null and puts the reason into error[0] when there is no way. */
  public static Way find(File segments, File profile, Map<String, String> settings, double[] stops, int alternative, String[] error, long limitMs, Integer heading) {
    List<OsmNodeNamed> wps = new ArrayList<>();
    for (int i = 0; i < stops.length; i += 2) {
      OsmNodeNamed n = new OsmNodeNamed();
      n.name = i == 0 ? "from" : i == stops.length - 2 ? "to" : "via" + i / 2;
      n.ilat = (int) Math.round((stops[i] + 90) * 1e6);
      n.ilon = (int) Math.round((stops[i + 1] + 180) * 1e6);
      wps.add(n);
    }
    RoutingContext rc = new RoutingContext();
    rc.localFunction = profile.getAbsolutePath();
    rc.memoryclass = 128;
    rc.keyValues = new HashMap<>(settings);
    rc.setAlternativeIdx(alternative);
    rc.turnInstructionMode = 1;
    if (heading != null) { rc.startDirection = heading; rc.forceUseStartDirection = true; }
    RoutingEngine e = new RoutingEngine(null, null, segments, wps, rc);
    e.quite = true;
    e.doRun(limitMs);
    OsmTrack t = e.getFoundTrack();
    if (e.getErrorMessage() != null || t == null || t.nodes.size() < 2) { error[0] = e.getErrorMessage() == null ? "no way" : e.getErrorMessage(); return null; }
    Way w = new Way();
    int n = t.nodes.size();
    w.points = new double[n * 4];
    w.way = new String[n];
    w.node = new String[n];
    float last = 0;
    for (int i = 0; i < n; i++) {
      OsmPathElement p = t.nodes.get(i);
      last = Math.max(last, p.getTime());
      w.points[i * 4] = p.getILat() / 1e6 - 90;
      w.points[i * 4 + 1] = p.getILon() / 1e6 - 180;
      w.points[i * 4 + 2] = p.getSElev() == Short.MIN_VALUE ? Double.NaN : p.getElev();
      w.points[i * 4 + 3] = last;
      if (p.message != null) { w.way[i] = p.message.wayKeyValues; w.node[i] = p.message.nodeKeyValues; }
    }
    w.meters = t.distance;
    List<VoiceHint> h = t.voiceHints == null ? new ArrayList<VoiceHint>() : t.voiceHints.list;
    w.turns = new int[h.size() * 3];
    int k = 0;
    for (VoiceHint v : h) { w.turns[k++] = v.indexInTrack; w.turns[k++] = kind(v.cmd); w.turns[k++] = Math.abs(v.roundaboutExit); }
    return w;
  }

  private static int kind(int c) {
    switch (c) {
      case VoiceHint.TL: return 15;
      case VoiceHint.TSLL: return 16;
      case VoiceHint.TSHL: return 14;
      case VoiceHint.TR: return 10;
      case VoiceHint.TSLR: return 9;
      case VoiceHint.TSHR: return 11;
      case VoiceHint.KL: return 24;
      case VoiceHint.KR: return 23;
      case VoiceHint.TLU: case VoiceHint.TU: return 13;
      case VoiceHint.TRU: return 12;
      case VoiceHint.RNDB: case VoiceHint.RNLB: return 26;
      case VoiceHint.EL: return 21;
      case VoiceHint.ER: return 20;
      default: return 8;
    }
  }
}
