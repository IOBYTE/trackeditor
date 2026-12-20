/*
 *   StripsCheck.java
 *
 *    This file is part of the track editor.
 *
 *    The track editor is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 2 of the License, or
 *    (at your option) any later version.
 *
 *    The track editor is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 */
package utils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import utils.check.CheckMessage;
import utils.check.LoadedTrack;
import utils.check.TrackChecker;
import utils.check.TrackLoader;
import utils.circuit.Segment;
import utils.circuit.SegmentSide;
import utils.circuit.SideStrip;

/**
 * Checks a side's strips (SideStrip, CSR experimental): given to a segment of a
 * CSR version 4 track, saved as the "Strips" section of its side with numbered
 * sections, read back the same with nothing left unread, kept but neither saved
 * nor drawn with the experimental preference off (and the checker says so),
 * drawn inside the side, and the checker's notes on strips that are too wide, have
 * a negative width or no surface. The track's files aren't changed.
 *
 * Usage: StripsCheck track-directory (CSR, version 4). Exit codes: 0 all ok, 1 a
 * check failed, 2 it couldn't run.
 */
public class StripsCheck
{
	private static int failed;

	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		LoadedTrack t = load(new File(dir, dir.getName() + ".xml"), true, null);
		if (t.getTrackData().getHeader().getVersion() != 4)
		{
			System.out.println(dir + " isn't a version 4 track");
			System.exit(2);
		}
		// a segment whose sides are at least 2 m wide at both ends
		Segment segment = null;
		double[] left = null, right = null;
		for (Segment s : t.getTrackData().getSegments())
		{
			left = s.sideWidthsAtEnds(false);
			right = s.sideWidthsAtEnds(true);
			if (left != null && right != null && Math.min(Math.min(left[0], left[1]), Math.min(right[0], right[1])) > 2)
			{
				segment = s;
				break;
			}
		}
		if (segment == null)
		{
			System.out.println("no segment with both sides over 2 m wide");
			System.exit(2);
		}
		String name = segment.getName();
		String surface = segment.getRight().getSideSurface() != null ? segment.getRight().getSideSurface() : "grass";
		// laid out from the inner edge: the first 0.3 m out, the next where it ends, the last to the barrier
		List<SideStrip> strips = Arrays.asList(new SideStrip(0.3, Double.NaN, 0.5, 1.0, surface), new SideStrip(0.25, Double.NaN, surface),
			new SideStrip(Double.NaN, Double.NaN, surface));
		segment.getRight().setStrips(strips);
		segment.getLeft().setStrips(Arrays.asList(new SideStrip(Double.NaN, 0.75, surface), new SideStrip(Double.NaN, Double.NaN, surface)));
		check(segment.getRight().getStrips().get(1).getEndWidth() == 0.25, "one width given holds at both ends", "");
		check(segment.getRight().getStrips().get(0).getEndDistance() == 0.3, "one distance given holds at both ends", "");
		double[][] at0 = SideStrip.slices(strips, 0, 3), at1 = SideStrip.slices(strips, 1, 3);
		check(at0.length == 7 && near(at0[0], 0, 0.3) && near(at0[1], 0.3, 0.8) && near(at0[3], 0.8, 1.05) && near(at0[5], 1.05, 3)
			&& near(at0[6], 3, 3) && near(at1[1], 0.3, 1.3) && near(at1[3], 1.3, 1.55) && near(at1[5], 1.55, 3),
			"laid out from the inner edge: distances, then where the one before ends, the last to the outer edge",
			Arrays.deepToString(at0) + " / " + Arrays.deepToString(at1));
		double[][] gap = SideStrip.slices(Arrays.asList(new SideStrip(1, 1, surface), new SideStrip(2, 2, 0.5, 0.5, surface)), 0, 4);
		check(near(gap[1], 0, 1) && near(gap[2], 1, 2) && near(gap[3], 2, 2.5) && near(gap[4], 2.5, 4),
			"the own surface fills a gap and past the last strip", Arrays.deepToString(gap));
		double[][] cut = SideStrip.slices(Arrays.asList(new SideStrip(1, 1, 1, 1, surface), new SideStrip(1.5, 1.5, 1, 1, surface),
			new SideStrip(5, 5, surface)), 0, 3);
		check(near(cut[3], 2, 3) && near(cut[5], 3, 3), "a strip inside the one before starts where it ends; cut off at the outer edge",
			Arrays.deepToString(cut));
		SideStrip half = strips.get(0).between(0, 0.5);
		check(half.getStartDistance() == 0.3 && half.getEndWidth() == 0.75 && !strips.get(2).between(0.5, 1).hasWidth(), "split in two", half + "");

		// a copy is its own
		SegmentSide copy = new SegmentSide(true);
		copy.set(segment.getRight());
		copy.setStrips(null);
		check(segment.getRight().getStrips().size() == 3, "a copy's strips are its own", "");

		// drawn: one outline each, inside the side
		segment.calcShape(t);
		List<java.awt.geom.Path2D.Double> outlines = segment.stripOutlines(true);
		check(outlines.size() == 3 && !outlines.get(0).getBounds2D().isEmpty() && !outlines.get(1).getBounds2D().isEmpty()
			&& !outlines.get(2).getBounds2D().isEmpty(), "drawn, one outline per strip",
			outlines.size() + " outlines");

		// saved and read back
		File out = new File(Files.createTempDirectory("strips").toFile(), dir.getName() + ".xml");
		new plugin.torcs.XmlWriter(t).writeXml(out.getPath(), t.getTrackData().getHeader().getName());
		String xml = new String(Files.readAllBytes(out.toPath()), "UTF-8");
		check(xml.contains("<section name=\"Strips\">") && xml.contains("<section name=\"1\">") && xml.contains("<section name=\"3\">")
			&& xml.contains("name=\"start distance\" unit=\"m\" val=\"0.3\"")
			&& xml.contains("name=\"start width\" unit=\"m\" val=\"0.5\"") && xml.contains("name=\"end width\" unit=\"m\" val=\"1.0\""),
			"saved as a Strips section with numbered strips", "");
		List<String> notices = new ArrayList<String>();
		LoadedTrack back = load(out, true, notices);
		Segment b = find(back, name);
		check(b != null && b.getRight().getStrips().equals(strips) && b.getLeft().getStrips().equals(segment.getLeft().getStrips()), "read back the same",
			b == null ? "no segment " + name : b.getRight().getStrips() + " / " + b.getLeft().getStrips());
		boolean unread = false;
		for (String n : notices)
			unread |= n.contains("Strips") || n.contains("start width\" in") && n.contains(name);
		check(!unread, "nothing left unread", notices.toString());
		// (the game's surfaces aren't here, so not finding them doesn't count)
		List<String> notes = messages(back, " Side strip");
		notes.addAll(messages(back, " Side's strips"));
		notes.removeIf(m -> m.endsWith(" not found"));
		check(notes.isEmpty(), "nothing from the checker when they fit", notes.toString());

		// with the experimental preference off: read and kept, the checker says so, not saved
		LoadedTrack off = load(out, false, null);
		Segment o = find(off, name);
		check(o != null && o.getRight().getStrips().equals(strips), "read with the preference off", "");
		check(!messages(off, "strips with surfaces of their own").isEmpty(), "the checker says they're kept but not saved", "");
		File out2 = new File(out.getParentFile(), "off.xml");
		new plugin.torcs.XmlWriter(off).writeXml(out2.getPath(), off.getTrackData().getHeader().getName());
		check(!new String(Files.readAllBytes(out2.toPath()), "UTF-8").contains("\"Strips\""), "not saved with the preference off", "");

		// the checker: too wide, negative, no width but not last, inside the one before, short of the barrier, no surface
		SideStrip fill = new SideStrip(Double.NaN, Double.NaN, surface);
		b.getRight().setStrips(Arrays.asList(new SideStrip(right[0] + 1, right[1] + 1, surface)));
		check(!messages(back, "past the side's outer edge").isEmpty(), "too wide: cut off at the side's outer edge", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(right[0] + 1, right[0] + 1, 1, 1, surface)));
		check(!messages(back, "so it isn't there").isEmpty(), "starts past the outer edge", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(-1, 0.5, surface), fill));
		check(!messages(back, "negative width").isEmpty(), "a negative width", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(-1, 0, 0.5, 0.5, surface), fill));
		check(!messages(back, "negative distance").isEmpty(), "a negative distance", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(Double.NaN, Double.NaN, surface), new SideStrip(1, 1, surface)));
		check(!messages(back, "has no width").isEmpty(), "no width but not the last", "");
		b.getRight().setStrips(Arrays.asList(fill));
		check(messages(back, "has no width").isEmpty() && messages(back, " Side strip").stream().allMatch(m -> m.endsWith(" not found")),
			"the last without widths is fine", messages(back, " Side strip").toString());
		b.getRight().setStrips(Arrays.asList(new SideStrip(0, 0, 1, 1, surface), new SideStrip(0.5, 0.5, 0.5, 0.5, surface), fill));
		check(!messages(back, "inside strip 1").isEmpty(), "inside the strip before", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(1, 1, surface)));
		boolean locked = b.getRight().isBarrierLocked();
		b.getRight().setBarrierLocked(true);
		check(!messages(back, "short of the side's outer edge").isEmpty(), "short of a locked barrier", "");
		b.getRight().setBarrierLocked(false);
		check(messages(back, "short of the side's outer edge").isEmpty(), "short of a barrier not locked: fine", "");
		b.getRight().setBarrierLocked(locked);
		b.getRight().setStrips(Arrays.asList(new SideStrip(1, 1, null), fill));
		check(!messages(back, "has no surface").isEmpty(), "no surface", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(1, 1, "no-such-surface-here"), fill));
		check(!messages(back, "strip 1 surface no-such-surface-here").isEmpty(), "its surface is checked", messages(back, "no-such").toString());

		// a refit where the side isn't on mapped ground: its strips kept while they fit, gone once they don't
		List<double[][]> farWay = new ArrayList<double[][]>();
		farWay.add(new double[][] { { 1e6, 1e6 }, { 1e6 + 1, 1e6 }, { 1e6, 1e6 + 1 } });
		List<utils.circuit.RoadSurface.Ground> far = new ArrayList<utils.circuit.RoadSurface.Ground>();
		far.add(new utils.circuit.RoadSurface.Ground("sand", farWay));
		java.util.function.BiPredicate<Segment, Boolean> only = (sg, r) -> sg == b && r;
		List<SideStrip> fitting = Arrays.asList(new SideStrip(0.5, Double.NaN, 1, 1, surface), fill);
		b.getRight().setStrips(fitting);
		check(utils.circuit.RoadSurface.sideStrips(back, far, only, null, false).isEmpty() && b.getRight().getStrips().equals(fitting),
			"a refit off mapped ground keeps strips that fit", "");
		b.getRight().setStrips(Arrays.asList(new SideStrip(right[0] + 1, right[1] + 1, surface)));
		List<utils.circuit.RoadSurface.SideSurface> stale = utils.circuit.RoadSurface.sideStrips(back, far, only, null, false);
		check(stale.size() == 1 && stale.get(0).strips != null && stale.get(0).strips.isEmpty(), "a refit off mapped ground clears strips that no longer fit",
			stale.isEmpty() ? "none" : stale.get(0).strips + "");
		check(SideStrip.fits(fitting, right[0], right[1], true) && !SideStrip.fits(Arrays.asList(new SideStrip(1, 1, surface)), right[0], right[1], true)
			&& SideStrip.fits(Arrays.asList(new SideStrip(1, 1, surface)), right[0], right[1], false)
			&& !SideStrip.fits(Arrays.asList(new SideStrip(right[0] + 1, right[1] + 1, surface)), right[0], right[1], false),
			"fits: reaching a locked barrier, never past the edge", "");

		borderStrips(t, dir, name);

		System.out.println(failed == 0 ? "all checks ok" : failed + " checks failed");
		System.exit(failed == 0 ? 0 : 1);
	}

	/**
	 * Border strips (utils.circuit.BorderStrip): laid out from the road's edge after the
	 * border's own slice, saved and read back, split, checked, and the curb's height
	 * across the border as the game has it
	 */
	private static void borderStrips(LoadedTrack t, File dir, String name) throws Exception
	{
		String P = utils.circuit.BorderStrip.PLAN, C = utils.circuit.BorderStrip.CURB, W = utils.circuit.BorderStrip.WALL, F = utils.circuit.BorderStrip.FENCE;
		double N = Double.NaN;
		List<utils.circuit.BorderStrip> pit = Arrays.asList(
			new utils.circuit.BorderStrip(null, 0.5, N, 1, N, N, N, "asphalt", null, N, null, null),
			new utils.circuit.BorderStrip(W, N, N, 0.3, N, 1, N, "wall", null, 2.5, "barrier-grille", utils.circuit.BorderStrip.MIDDLE),
			new utils.circuit.BorderStrip(C, N, N, 0.5, 1.0, 0.05, N, null, null, N, null, null),
			new utils.circuit.BorderStrip(F, N, N, N, N, N, N, null, "fence2", 2, "barrier-grille", null),
			new utils.circuit.BorderStrip(P, N, N, N, N, N, N, "grass", null, N, null, null));
		double[][] s0 = utils.circuit.BorderStrip.slices(pit, 0, 6), s1 = utils.circuit.BorderStrip.slices(pit, 1, 6);
		check(s0.length == 6 && near(s0[0], 0, 0.5) && near(s0[1], 0.5, 1.5) && near(s0[2], 1.5, 1.8) && near(s0[3], 1.8, 2.3) && near(s0[4], 2.3, 2.3)
			&& near(s0[5], 2.3, 6) && near(s1[3], 1.8, 2.8) && near(s1[5], 2.8, 6),
			"border: its own slice to the first strip's distance, the strips on from there, a fence 0 wide, the last to the outer edge",
			Arrays.deepToString(s0) + " / " + Arrays.deepToString(s1));
		check(utils.circuit.BorderStrip.ownWidth(pit, 0, 6) == 0.5 && utils.circuit.BorderStrip.ownWidth(new ArrayList<utils.circuit.BorderStrip>(), 0, 6) == 6,
			"border: its own slice's width", "");
		// a run-off with a kerb, as the import makes one (the pit lane fit and the walls keep it as a run-off): one plan
		// strip out to the edge after the border's own curb
		check(utils.circuit.BorderStrip.isRunoff(java.util.Arrays.asList(new utils.circuit.BorderStrip(null, 1, N, N, N, N, N, "asphalt-red", null, N, null, null)))
			&& !utils.circuit.BorderStrip.isRunoff(pit) && !utils.circuit.BorderStrip.isRunoff(new ArrayList<utils.circuit.BorderStrip>())
			&& !utils.circuit.BorderStrip.isRunoff(java.util.Arrays.asList(new utils.circuit.BorderStrip(W, 0.3, 0.3, null))),
			"border: a run-off with a kerb", "");
		check(utils.circuit.BorderStrip.fits(pit, 6, 6) && !utils.circuit.BorderStrip.fits(pit, 2, 2)
			&& !utils.circuit.BorderStrip.fits(pit.subList(0, 4), 6, 6), "border: fits, reaching its outer edge, not past it", "");
		check(pit.get(1).fenceHeight() == 2.5 && pit.get(1).fenceAcross() == 0.5 && pit.get(1).hasFence() && !pit.get(0).hasFence()
			&& pit.get(2).heightAt(1) == 0.05 && pit.get(1).heightAt(0) == 1 && pit.get(3).widthAt(0) == 0
			&& new utils.circuit.BorderStrip(W, 0.3, 0.3, null).fenceHeight() == 0 && new utils.circuit.BorderStrip(F, N, N, null).fenceHeight() == 4,
			"border: effective values and defaults", "");
		utils.circuit.BorderStrip half = pit.get(2).between(0.5, 1);
		check(half.getStartWidth() == 0.75 && half.getEndWidth() == 1.0 && pit.get(0).between(0, 0.5).getEndDistance() == 0.5
			&& Double.isNaN(pit.get(4).between(0, 0.5).getStartWidth()), "border: split in two", half + "");

		// saved and read back, on a segment of the track: its own curb then the strips
		Segment seg = null;
		for (Segment s : t.getTrackData().getSegments())
			if (!s.getName().equals(name))
			{
				seg = s;
				break;
			}
		SegmentSide b = seg.getLeft();
		b.setBorderStyle("curb");
		b.setBorderWidth(6);
		b.setBorderStartWidth(N);
		b.setBorderEndWidth(N);
		b.setBorderHeight(0.05);
		b.setBorderStrips(pit);
		File out = new File(Files.createTempDirectory("borderstrips").toFile(), dir.getName() + ".xml");
		new plugin.torcs.XmlWriter(t).writeXml(out.getPath(), t.getTrackData().getHeader().getName());
		String xml = new String(Files.readAllBytes(out.toPath()), "UTF-8");
		check(xml.contains("name=\"fence position\" val=\"middle\"") && xml.contains("name=\"start distance\" unit=\"m\" val=\"0.5\"")
			&& xml.contains("name=\"style\" val=\"fence\""), "border: saved as a Strips section with its keys", "");
		List<String> notices = new ArrayList<String>();
		LoadedTrack back = load(out, true, notices);
		Segment bs = find(back, seg.getName());
		check(bs != null && bs.getLeft().getBorderStrips().equals(pit), "border: read back the same", bs == null ? "" : bs.getLeft().getBorderStrips() + "");
		List<String> notes = messages(back, " Border strip");
		notes.removeIf(m -> m.endsWith(" not found"));
		check(notes.isEmpty(), "border: nothing from the checker when they fit", notes.toString());

		// the curb's heights across the border as the game has them: the border's own curb rising to its height over its
		// own slice, the curb strip rising from its inner edge to its height, the plans and the wall's foot on the plane
		utils.circuit.GameTrack g = utils.circuit.GameTrack.build(back);
		utils.circuit.GameTrack.Seg border = null;
		for (utils.circuit.GameTrack.Seg m : g.segs)
			if (seg.getName().equals(m.name) && m.side(utils.circuit.GameTrack.TR_SIDE_LFT) != null
				&& m.side(utils.circuit.GameTrack.TR_SIDE_LFT).strips != null)
			{
				border = m.side(utils.circuit.GameTrack.TR_SIDE_LFT);
				break;
			}
		if (border == null)
			check(false, "border: the game's border step has the strips", "");
		else
		{
			float w = utils.circuit.GameTrack.width(border, 0);
			// on the left side toRight 0 is the road's edge
			float ground = g.groundL(border, 0, 1.0f), onPlan = g.heightL(border, 0, 1.0f);
			float curbFoot = g.heightL(border, 0, 1.81f), curbTop = g.heightL(border, 0, 2.29f), past = g.heightL(border, 0, 3.0f);
			float ownTop = g.heightL(border, 0, 0.49f), ownGround = g.groundL(border, 0, 0.49f);
			check(Math.abs(onPlan - ground) < 1e-4 && curbFoot - g.groundL(border, 0, 1.81f) < 0.002
				&& Math.abs(curbTop - g.groundL(border, 0, 2.29f) - 0.05 * 0.49 / 0.5) < 0.003 && Math.abs(past - g.groundL(border, 0, 3.0f)) < 1e-4
				&& ownTop - ownGround > 0.04, "border: heights across it: the own curb, a plan, a curb strip, past it",
				String.format(java.util.Locale.US, "w %.2f plan %.4f/%.4f curb foot %.4f top %.4f past %.4f own %.4f/%.4f", w, onPlan, ground, curbFoot,
					curbTop, past, ownTop, ownGround));
		}

		// the checker: a strip without widths before the last, distances on the second, a last strip with widths
		bs.getLeft().setBorderStrips(Arrays.asList(new utils.circuit.BorderStrip(null, N, N, "asphalt"),
			new utils.circuit.BorderStrip(null, 1, 1, 1, 1, N, N, "asphalt", null, N, null, null), new utils.circuit.BorderStrip(null, 1, 1, "grass")));
		check(!messages(back, "Border strip 1 has no width").isEmpty() && !messages(back, "only the first strip takes them").isEmpty()
			&& !messages(back, "is the last and has widths").isEmpty(), "border: the checker's layout rules", messages(back, "Border strip").toString());
		bs.getLeft().setBorderStrips(null);
	}

	private static boolean near(double[] slice, double in, double out)
	{
		return Math.abs(slice[0] - in) < 1e-9 && Math.abs(slice[1] - out) < 1e-9;
	}

	private static LoadedTrack load(File file, boolean variable, List<String> notices) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(variable);
		return TrackLoader.load(file, settings, (title, message, error) -> {
			if (notices != null)
				notices.add(message);
		});
	}

	private static Segment find(LoadedTrack t, String name)
	{
		for (Segment s : t.getTrackData().getSegments())
			if (s.getName().equals(name))
				return s;
		return null;
	}

	private static List<String> messages(LoadedTrack t, String containing)
	{
		List<String> found = new ArrayList<String>();
		for (CheckMessage m : new TrackChecker(t).check())
			if (m.toString().contains(containing))
				found.add(m.toString());
		return found;
	}

	private static void check(boolean ok, String what, String detail)
	{
		System.out.println((ok ? "ok: " : "FAILED: ") + what + (ok || detail.isEmpty() ? "" : " (" + detail + ")"));
		if (!ok)
			failed++;
	}
}
