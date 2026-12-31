package gui.view3d;

import java.util.Locale;

import utils.GameType;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.circuit.GameTrack;
import utils.circuit.GameTrack.Seg;
import utils.circuit.Pits;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.SegmentSplitter;
import utils.circuit.Surface;
import utils.geo.OsmPitInputs;
import utils.geo.OsmPits;
import utils.geo.PitLaneFit;

/**
 * Checks the way through the pits that the 3D view's Drive takes (PitDrive), on the
 * checker's oval with pits put on it by the pit generator, across the start line on
 * the right and after it on the left. It fails when:
 * <ul>
 * <li>a track without pits has a way through them, or one with them hasn't;</li>
 * <li>beside the pits it isn't between the pit wall and the lane's outer edge, or at
 * its ends isn't on the road;</li>
 * <li>where the lane is past a strip of grass, it goes over the grass and isn't in the
 * lane;</li>
 * <li>it has a step in it, or the way over to it before the entry and back after the
 * exit goes off the road;</li>
 * <li>the speed limit isn't the pits' (km/h, mph, m/s without units, 25 m/s without
 * one), isn't kept to from the pit start to the pit end, or the car would have to
 * brake harder for it than it does.</li>
 * </ul>
 * Usage: PitDriveCheck track.xml
 */
public class PitDriveCheck
{
	private static int	failed;

	private PitDriveCheck()
	{
	}

	/**
	 * Runs the checks.
	 *
	 * @param args the checker's oval
	 * @throws Exception it can't be read
	 */
	public static void main(String[] args) throws Exception
	{
		LoadedTrack none = track(args[0]);
		check(PitDrive.of(GameTrack.build(none), none.getPits()) == null, "no pits: no way through them", "");
		// the oval is 514 m round: across the start line, and after it
		drive(args[0], "right", 420, 470, 60, 95);
		drive(args[0], "left", 110, 270, 345, 380);

		strip(args[0]);

		Pits pits = new Pits();
		check(PitDrive.limit(pits) == 25, "no limit: 25 m/s", PitDrive.limit(pits) + "");
		pits.setSpeedLimitValue(80);
		check(PitDrive.limit(pits) == 80, "80 without units: m/s, as the games read it", PitDrive.limit(pits) + "");
		pits.setSpeedLimitUnits("kph");
		check(Math.abs(PitDrive.limit(pits) - 22.222) < 0.001, "80 kph", PitDrive.limit(pits) + "");
		pits.setSpeedLimitUnits("km/h");
		check(Math.abs(PitDrive.limit(pits) - 22.222) < 0.001, "80 km/h", PitDrive.limit(pits) + "");
		pits.setSpeedLimitUnits("mph");
		check(Math.abs(PitDrive.limit(pits) - 35.763) < 0.001, "80 mph", PitDrive.limit(pits) + "");
		System.out.println(failed == 0 ? "Pit drive: all as expected" : failed + " FAILED");
		System.exit(failed == 0 ? 0 : 1);
	}

	/** Puts pits on the oval and checks the way through them. */
	private static void drive(String file, String side, double entry, double start, double end, double exit) throws Exception
	{
		LoadedTrack t = track(file);
		OsmPits.Proposal p = new OsmPits.Proposal();
		p.side = side;
		p.entry = entry;
		p.start = p.buildingsStart = start;
		p.end = p.buildingsEnd = end;
		p.exit = exit;
		p.pits = 4;
		p.speedLimit = 60;
		p.entryAttached = p.pitsAttached = p.exitAttached = true;
		String problem = OsmPitInputs.of(t, p, 0, Double.NaN).add(t);
		GameTrack track = GameTrack.build(t);
		PitDrive d = problem == null ? PitDrive.of(track, t.getPits()) : null;
		check(d != null, side + ": a way through the pits", problem == null ? "" : problem);
		if (d == null)
			return;
		boolean right = side.equals("right");
		double total = track.length(), inner = 1e9, outer = 1e9, step = 0, off = 1e9;
		double[] last = null;
		for (double s = 0; s <= total; s += 0.5)
		{
			double where = (d.entry - 150 + s + total) % total, in = ((where - d.entry) % total + total) % total;
			double[] at = d.at(where), merging = d.merging(where), place = at != null ? at : merging;
			if (at != null && merging != null)
				step = 1e9;
			// how far it goes for half a meter along the track (as far out as it is it can be some more)
			if (place != null && last != null && at != null)
				step = Math.max(step, Math.hypot(place[0] - last[0], place[1] - last[1]));
			last = at != null ? place : null;
			if (place == null)
				continue;
			double out = out(track, where, place, right);
			Seg seg = track.segAt(where), border = right ? seg.rside : seg.lside, lane = right ? border.rside : border.lside;
			if (at != null && in > d.start + 20 && in < d.end - 20)
			{
				inner = Math.min(inner, out - border.width);
				outer = Math.min(outer, border.width + lane.width - out);
			}
			else if (at == null)
				off = Math.min(off, -out);
		}
		check(inner > 1 && outer > 1, side + ": beside the pits between the pit wall and the lane's outer edge",
			String.format(Locale.US, "%.2f m from the wall and %.2f m from the edge at least", inner, outer));
		check(d.out[0] < -1 && d.out[d.out.length - 1] < -1, side + ": on the road at its ends", String.format(Locale.US, "%.2f and %.2f m", d.out[0], d.out[d.out.length - 1]));
		check(off > 1, side + ": going over to it and back on the road", String.format(Locale.US, "%.2f m from its edge at least", off));
		check(step < 0.75, side + ": no step in it", String.format(Locale.US, "%.2f m at most for 0.5 m along the track", step));

		// driven at up to 200 km/h, as CameraPlayer does
		double speed = 55, where = (d.entry - 200 + total) % total, over = 0, slowest = 55, brake = 0;
		boolean limited = false;
		for (int i = 0; i < 4000; i++)
		{
			double next = Math.min(speed + 7 * 0.01, Math.min(55, d.allowed(where)));
			brake = Math.max(brake, (speed - next) / 0.01);
			speed = i == 0 ? next : speed;
			speed = next;
			if (i == 0)
				brake = 0;
			where = (where + speed * 0.01) % total;
			slowest = Math.min(slowest, speed);
			if (d.limited(where))
			{
				limited = true;
				over = Math.max(over, speed - d.limit);
			}
		}
		check(limited && Math.abs(d.limit - 60 / 3.6) < 1e-6 && over < 0.15 && slowest > d.limit - 0.01, side + ": 60 km/h kept to from the pit start to the pit end",
			String.format(Locale.US, "%.2f m/s over at most", over));
		check(brake < 1.1 * PitDrive.BRAKING, side + ": braking for it in time", String.format(Locale.US, "%.1f m/s2 at most", brake));
	}

	/**
	 * A lane past a strip of grass (a border, CSR's variable widths, as Fit the Lane has
	 * it) that opens out over 40 m: checks the way through is in the lane, not on the
	 * grass, as soon as the strip is there, and in the lane from its start where it's
	 * wide enough.
	 */
	private static void strip(String file) throws Exception
	{
		LoadedTrack t = track(file, GameType.CARS_SPORTS_RACING);
		t.setVariableBorderWidthPreference(true);
		SegmentSplitter splitter = new SegmentSplitter(t);
		utils.SegmentVector segments = t.getTrackData().getSegments();
		// front (100 m) in four: the strip opens over 40 m, is 4 m wide on past the entry's end and the pits, and closes
		Segment opens = segments.get(0), entry = splitter.splitAtFraction(opens, 0.4), pits = splitter.splitAtFraction(entry, 0.05 / 0.6), closes = splitter.splitAtFraction(pits, 0.15 / 0.55);
		Segment[] lane = { opens, entry, pits, closes };
		double[][] strip = { { 0, 4 }, { 4, 4 }, { 4, 4 }, { 4, 0 } };
		for (int i = 0; i < lane.length; i++)
		{
			SegmentSide side = lane[i].getRight();
			side.setBorderWidth(Double.NaN);
			side.setBorderStartWidth(strip[i][0]);
			side.setBorderEndWidth(strip[i][1]);
			side.setBorderHeight(0);
			side.setBorderSurface("grass");
			side.setBorderStyle("plan");
			side.setSideStartWidth(i == 2 ? 15 : 5);
			side.setSideEndWidth(i == 2 ? 15 : 5);
			side.setSideSurface(i == 2 ? "asphalt-pits" : "asphalt");
		}
		Pits p = new Pits();
		p.setSide("right");
		p.setEntry(opens.getName());
		p.setStart(pits.getName());
		p.setEnd(pits.getName());
		p.setExit(closes.getName());
		t.getTrackData().getMainTrack().setPits(p);
		PitLaneFit.reshape(t);
		GameTrack track = GameTrack.build(t);
		PitDrive d = PitDrive.of(track, t.getPits());
		check(d != null, "past a strip of grass: a way through the pits", "");
		if (d == null)
			return;
		double least = 1e9, most = 1e9;
		int places = 0;
		for (double in = 0; in <= d.exit; in += 0.5)
		{
			double where = (d.entry + in) % track.length();
			Seg seg = track.segAt(where), border = seg.rside, lanes = border.rside;
			double length = where - seg.lgfromstart, wide = GameTrack.width(border, (float) length);
			if (!(wide > 2.5))
				continue;
			places++;
			double out = out(track, where, d.at(where), true);
			least = Math.min(least, out - wide);
			most = Math.min(most, wide + GameTrack.width(lanes, (float) length) - out);
		}
		check(places > 80 && least > 0.8 && most > 0.8, "past a strip of grass: in the lane, not on the grass, all along it",
			String.format(Locale.US, "%.2f m from the grass and %.2f m from the lane's outer edge at least", least, most));
		check(d.out[0] < -1 && d.out[d.out.length - 1] < -1, "past a strip of grass: on the road at its ends", "");
	}

	/** @return how far outside the road's edge on the pit side a point is, square to it where it is along the track */
	private static double out(GameTrack track, double where, double[] at, boolean right)
	{
		Seg seg = track.segAt(where);
		double length = where - seg.lgfromstart;
		float along = (float) (seg.type == GameTrack.TR_STR ? length : length / seg.radius);
		float[] edge = GameTrack.local2Global(seg, along, right ? 0 : GameTrack.width(seg, along)), middle = GameTrack.local2Global(seg, along, GameTrack.width(seg, along) / 2);
		double nx = edge[0] - middle[0], ny = edge[1] - middle[1], n = Math.hypot(nx, ny);
		return ((at[0] - edge[0]) * nx + (at[1] - edge[1]) * ny) / n;
	}

	/** The oval, with the surfaces a game's data has for pits. */
	private static LoadedTrack track(String file) throws Exception
	{
		return track(file, GameType.SPEED_DREAMS);
	}

	private static LoadedTrack track(String file, GameType game) throws Exception
	{
		LoadedTrack t = TrackLoader.load(new java.io.File(file), new LoadedTrack(game, "", ""), (title, message, error) -> {
		});
		for (String name : new String[] { "asphalt", "asphalt-pits", "b-asphalt-l1p" })
		{
			Surface surface = new Surface();
			surface.setName(name);
			t.getTrackData().getSurfaces().add(surface);
		}
		PitLaneFit.reshape(t);
		return t;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok      " : "FAILED  ") + what + (detail.isEmpty() ? "" : ": " + detail));
		if (!ok)
			failed++;
	}
}
