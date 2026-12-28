package utils.circuit;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import utils.GameType;
import utils.SegmentVector;
import utils.TrackData;
import utils.check.LoadedTrack;
import utils.check.TrackLoader;
import utils.geo.Barriers;
import utils.geo.InvisibleBarriers;
import utils.undo.Snapshot;
import utils.undo.Undo;
import utils.undo.UndoGroup;
import utils.undo.UndoInterface;
import utils.undo.UndoInvisibleBarriers;

/**
 * Undoes and redoes, on a track in memory, the edits whose undo went wrong before,
 * and checks the track comes back as it was each time (see README.md):
 *
 * - Undo tells its step listeners of each step added, undone and redone, and of
 *   nothing else: the open segment dialog starts its own step again on them;
 * - a step whose undo or redo fails stays the one to undo or redo, and a group with
 *   one that fails is undone or redone whole or not at all;
 * - a cut moved to a feature's change near a segment's start (SegmentCuts.split):
 *   the cameras and pits on that segment still name it after an undo, and the track
 *   comes back exactly (the rounding as the file has it is part of the step);
 * - a join (SegmentJoiner, as Import features' zippers make): the cameras and pits
 *   on the segment it takes out name the joined one, and undo gives them back;
 * - a segment deleted by hand (SegmentDeleter, the 2D view's Delete): the cameras
 *   and pits on it name the segment after it, the first for the last, and undo
 *   gives them back;
 * - a surface made for a barrier (GeneratedSurfaces, a Tecpro barrier): undo takes
 *   it and its texture out, redo puts them back, also after Properties' undo and redo;
 * - an edit kept in a file beside the track (UndoSourceFile: your barrier types):
 *   undo and redo put the file back;
 * - an invisible barrier given a kind, the kind cleared, and the line moved: undo
 *   and redo change just that, a line the barrier import added since kept;
 * - a step kept in a file (your barrier types, the invisible barriers, the
 *   background image) whose file can't be written: the undo or redo fails, and the
 *   step stays the one to undo or redo.
 *
 * The track's files aren't changed: what the edits write (a texture, the invisible
 * barriers' file) goes to a folder of its own.
 *
 * Usage: UndoCheck path/to/track-folder
 */
public class UndoCheck
{
	private static int	failed;
	/** where what the edits write goes, not the track's folder */
	private static File	scratch;

	public static void main(String[] args) throws Exception
	{
		File dir = new File(args[0]);
		File xml = new File(dir, dir.getName() + ".xml");
		if (!xml.isFile())
		{
			System.out.println("No " + xml + ": give a track's folder, its XML named as the folder.");
			System.exit(2);
		}
		scratch = Files.createTempDirectory("undo-check").toFile();
		try
		{
			System.out.println(dir.getName() + ":");
			stepListeners();
			failures();
			movedCut(load(xml));
			join(load(xml));
			deleteByHand(load(xml));
			generatedSurface(load(xml));
			invisibleBarrierKinds();
			sourceFile();
			fileFailures();
		}
		finally
		{
			File[] files = scratch.listFiles();
			if (files != null)
				for (File f : files)
					f.delete();
			scratch.delete();
		}
		System.out.println(failed == 0 ? "All passed." : failed + " failed.");
		System.exit(failed == 0 ? 0 : 1);
	}

	private static LoadedTrack load(File xml) throws Exception
	{
		LoadedTrack settings = new LoadedTrack(GameType.CARS_SPORTS_RACING, "", "");
		settings.setVariableBorderWidthPreference(true);
		LoadedTrack t = TrackLoader.load(xml, settings, (ti, m, e) -> {});
		t.getTrackData().calculateSegmentValues(t);
		// where a texture made for a surface is written: the editor's path, which loading
		// sets to the track's folder
		utils.Properties.getInstance().setPath(scratch.getPath());
		return t;
	}

	private static void check(String what, boolean ok, String otherwise)
	{
		System.out.println((ok ? "  ok      " : "  FAILED  ") + what + (ok ? "" : ": " + otherwise));
		if (!ok)
			failed++;
	}

	/** the segments' values, the surfaces, the cameras and the pits' segments */
	private static String state(LoadedTrack t)
	{
		TrackData data = t.getTrackData();
		data.calculateSegmentValues(t);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		PrintStream out = new PrintStream(bytes);
		data.getSegments().dump(out);
		for (Surface s : data.getSurfaces())
			out.println("surface " + s.getName());
		for (Camera c : data.getCameras())
			out.println("camera " + c.getName() + ": " + c.getSegment() + ", " + c.getFovStart() + ", " + c.getFovEnd());
		Pits p = data.getMainTrack().getPits();
		out.println("pits " + Arrays.asList(p.getEntry(), p.getStart(), p.getStartBuildings(), p.getStopBuildings(), p.getEnd(), p.getExit()));
		out.flush();
		return bytes.toString();
	}

	/** Undo tells its step listeners of each step added, undone and redone, and of nothing else */
	private static void stepListeners()
	{
		System.out.println(" Undo's step listeners:");
		Undo.clear();
		final UndoInterface step = new UndoInterface()
		{
			public void undo()
			{
			}

			public void redo()
			{
			}
		};
		final UndoInterface other = new UndoInterface()
		{
			public void undo()
			{
			}

			public void redo()
			{
			}
		};
		List<String> heard = new ArrayList<String>();
		Undo.addStepListener(s -> heard.add(s == step ? "step" : s == other ? "other" : "?"));
		Undo.add(step);
		Undo.undo();
		Undo.redo();
		Undo.pop();
		Undo.add(other);
		Undo.undo();
		Undo.popRedo();
		Undo.clear();
		List<String> expected = Arrays.asList("step", "step", "step", "other", "other");
		check("told of each step added, undone and redone, not of a pop or clear", heard.equals(expected), "told " + heard + ", not " + expected);
	}

	/** a step that throws, as one of a group's steps may */
	private static UndoInterface step(List<String> done, String name, boolean undoFails, boolean redoFails)
	{
		return new UndoInterface()
		{
			public void undo()
			{
				if (undoFails)
					throw new IllegalStateException(name + "'s undo fails");
				done.remove(name);
			}

			public void redo()
			{
				if (redoFails)
					throw new IllegalStateException(name + "'s redo fails");
				done.add(name);
			}

			public String getDescription()
			{
				return name;
			}
		};
	}

	/**
	 * A step whose undo or redo fails stays the one to undo or redo, and isn't told to
	 * the step listeners; a group with one that fails puts back what of it it did.
	 */
	private static void failures()
	{
		System.out.println(" A step whose undo or redo fails:");
		Undo.clear();
		List<String> done = new ArrayList<String>(Arrays.asList("a"));
		Undo.add(step(done, "a", true, false));
		boolean threw = false;
		try
		{
			Undo.undo();
		}
		catch (IllegalStateException e)
		{
			threw = true;
		}
		check("its undo fails: still the step to undo, nothing to redo", threw && "a".equals(Undo.undoDescription()) && !Undo.canRedo(),
			"undo " + Undo.undoDescription() + ", redo " + Undo.redoDescription() + (threw ? "" : ", and it didn't fail"));
		// a group: a, b, c done in that order; undone c, b, a; redone a, b, c
		Undo.clear();
		done = new ArrayList<String>(Arrays.asList("a", "b", "c"));
		UndoGroup group = new UndoGroup();
		group.add(step(done, "a", true, false));
		group.add(step(done, "b", false, false));
		group.add(step(done, "c", false, false));
		Undo.add(group, "the group");
		try
		{
			Undo.undo();
		}
		catch (IllegalStateException e)
		{
		}
		check("a group's first step's undo fails: the rest done again, still the step to undo", done.equals(Arrays.asList("a", "b", "c"))
			&& "the group".equals(Undo.undoDescription()) && !Undo.canRedo(), "done " + done + ", undo " + Undo.undoDescription() + ", redo " + Undo.redoDescription());
		Undo.clear();
		done = new ArrayList<String>(Arrays.asList("a", "b", "c"));
		group = new UndoGroup();
		group.add(step(done, "a", false, false));
		group.add(step(done, "b", false, true));
		group.add(step(done, "c", false, false));
		Undo.add(group, "the group");
		Undo.undo();
		try
		{
			Undo.redo();
		}
		catch (IllegalStateException e)
		{
		}
		check("a group's second step's redo fails: the first undone again, still the step to redo", done.isEmpty()
			&& "the group".equals(Undo.redoDescription()) && !Undo.canUndo(), "done " + done + ", undo " + Undo.undoDescription() + ", redo " + Undo.redoDescription());
		Undo.clear();
	}

	/**
	 * A cut moved to a feature's change 1 m into a segment B, after a straight A it
	 * can join (SegmentCuts.split): A takes that metre, and the piece after it takes
	 * B's name. A camera and the pit entry on B still name a segment after an undo.
	 */
	private static void movedCut(LoadedTrack t)
	{
		System.out.println(" A cut moved to a feature's change, a camera and the pit entry on that segment:");
		SegmentVector segments = t.getTrackData().getSegments();
		Segment a = null;
		for (Segment s : segments)
			if (s.getType().equals("str") && utils.circuit.SegmentSplitter.formulaLength(s) > 20)
			{
				a = s;
				break;
			}
		if (a == null)
		{
			System.out.println("  skipped: the track has no straight longer than 20 m");
			return;
		}
		// two straights one after the other
		Segment b = new utils.circuit.SegmentSplitter(t).splitAtFraction(a, 0.5);
		if (b == null)
		{
			check("the straight split in two to start from", false, "it couldn't be split");
			return;
		}
		Camera camera = new Camera();
		camera.setName("undo check");
		camera.setSegment(b.getName());
		t.getTrackData().getCameras().add(camera);
		t.getTrackData().getMainTrack().getPits().setEntry(b.getName());
		t.getTrackData().calculateSegmentValues(t);
		double[] starts = new double[segments.size() + 1];
		for (int i = 0; i < segments.size(); i++)
			starts[i + 1] = starts[i] + utils.circuit.SegmentSplitter.formulaLength(segments.get(i));
		double cut = starts[segments.indexOf(b)] + 1.0;
		String before = state(t);
		UndoGroup undo = new UndoGroup();
		utils.circuit.SegmentCuts.Result result = utils.circuit.SegmentCuts.split(t, Arrays.asList(cut), starts, Arrays.asList(cut), undo);
		if (result.moved != 1)
		{
			check("the cut moved to the segment before", false, result.split + " split, " + result.moved + " moved");
			return;
		}
		String after = state(t);
		check("done: the camera and the pit entry name a segment", named(t, camera), references(t, camera));
		undo.undo();
		check("undone: the track as it was", state(t).equals(before), "it isn't");
		check("undone: the camera and the pit entry name a segment", named(t, camera), references(t, camera));
		undo.redo();
		check("redone: the track as it was done", state(t).equals(after), "it isn't");
		undo.undo();
		check("undone again: the track as it was", state(t).equals(before), "it isn't");
	}

	/**
	 * A join (SegmentJoiner, as Import features' zippers make them: the segment before
	 * B joined to it, B's name kept): a camera and the pit exit on A, the segment taken
	 * out, name B after it, and A again after an undo.
	 */
	private static void join(LoadedTrack t)
	{
		System.out.println(" A join, a camera and the pit exit on the segment it takes out:");
		SegmentVector segments = t.getTrackData().getSegments();
		Segment a = null;
		for (Segment s : segments)
			if (s.getType().equals("str") && utils.circuit.SegmentSplitter.formulaLength(s) > 20)
			{
				a = s;
				break;
			}
		if (a == null)
		{
			System.out.println("  skipped: the track has no straight longer than 20 m");
			return;
		}
		Segment b = new utils.circuit.SegmentSplitter(t).splitAtFraction(a, 0.5);
		Camera camera = new Camera();
		camera.setName("undo check");
		camera.setSegment(a.getName());
		t.getTrackData().getCameras().add(camera);
		t.getTrackData().getMainTrack().getPits().setExit(a.getName());
		String nameA = a.getName(), nameB = b.getName();
		String before = state(t);
		UndoInterface join = utils.circuit.SegmentJoiner.join(t, a, nameB);
		if (join == null)
		{
			check("the two straights joined", false, "they couldn't be");
			return;
		}
		String after = state(t);
		Pits pits = t.getTrackData().getMainTrack().getPits();
		check("done: the camera and the pit exit name the joined segment, " + nameB, nameB.equals(camera.getSegment()) && nameB.equals(pits.getExit()),
			"the camera on " + camera.getSegment() + ", the pit exit " + pits.getExit());
		join.undo();
		pits = t.getTrackData().getMainTrack().getPits();
		check("undone: the track as it was, the camera and the pit exit on " + nameA, state(t).equals(before),
			"the camera on " + camera.getSegment() + ", the pit exit " + pits.getExit());
		join.redo();
		check("redone: the track as it was done", state(t).equals(after), "it isn't");
	}

	/**
	 * A segment deleted by hand (SegmentDeleter, the 2D view's Delete), a camera and the
	 * pit entry on it: the second segment, whose references then name the third, and
	 * the last, whose references then name the first.
	 */
	private static void deleteByHand(LoadedTrack t)
	{
		System.out.println(" A segment deleted by hand, a camera and the pit entry on it:");
		SegmentVector segments = t.getTrackData().getSegments();
		if (segments.size() < 3)
		{
			System.out.println("  skipped: the track has fewer than 3 segments");
			return;
		}
		deleted(t, segments.get(1), segments.get(2).getName());
		deleted(t, segments.lastElement(), segments.firstElement().getName());
	}

	/** Deletes the segment, undoes and redoes it, and undoes it again */
	private static void deleted(LoadedTrack t, Segment segment, String next)
	{
		String name = segment.getName();
		Camera camera = new Camera();
		camera.setName("undo check delete " + name);
		camera.setSegment(name);
		camera.setFovEnd(name);
		t.getTrackData().getCameras().add(camera);
		t.getTrackData().getMainTrack().getPits().setEntry(name);
		String before = state(t);
		UndoInterface delete = gui.view.SegmentDeleter.delete(t, segment);
		if (delete == null)
		{
			check(name + " deleted", false, "it wasn't");
			return;
		}
		String after = state(t);
		Pits pits = t.getTrackData().getMainTrack().getPits();
		check(name + " deleted: the camera and the pit entry name the segment after it, " + next,
			t.getTrackData().getSegments().getSegmentFromName(name) == null && next.equals(camera.getSegment()) && next.equals(camera.getFovEnd())
				&& next.equals(pits.getEntry()),
			references(t, camera) + ", the camera's view ending on " + camera.getFovEnd());
		delete.undo();
		check("  undone: the track as it was, the camera and the pit entry on " + name, state(t).equals(before), references(t, camera));
		delete.redo();
		check("  redone: the track as it was done", state(t).equals(after), "it isn't");
		delete.undo();
		t.getTrackData().getCameras().remove(camera);
	}

	private static boolean named(LoadedTrack t, Camera camera)
	{
		SegmentVector segments = t.getTrackData().getSegments();
		return segments.getSegmentFromName(camera.getSegment()) != null
			&& segments.getSegmentFromName(t.getTrackData().getMainTrack().getPits().getEntry()) != null;
	}

	private static String references(LoadedTrack t, Camera camera)
	{
		return "the camera on " + camera.getSegment() + ", the pit entry " + t.getTrackData().getMainTrack().getPits().getEntry();
	}

	/**
	 * A side given a Tecpro barrier (BarrierSides.apply, its type only): the surface
	 * is made for the track, undo takes it out again and redo puts it back, also when
	 * Properties' step before it is undone and redone (it puts back the surfaces as
	 * they were before it).
	 */
	private static void generatedSurface(LoadedTrack t)
	{
		System.out.println(" A barrier given a surface made for the track (a Tecpro barrier):");
		TrackData data = t.getTrackData();
		String name = GeneratedSurfaces.TECPRO;
		// as a track that doesn't have it yet, with the game's tire-wall to copy it from
		data.getSurfaces().removeIf(s -> s.getName().equals(name));
		for (Segment s : data.getSegments())
			for (SegmentSide side : new SegmentSide[] { s.getLeft(), s.getRight() })
				if (name.equals(side.getBarrierSurface()))
					side.setBarrierSurface(null);
		if (GeneratedSurfaces.find(data.getSurfaces(), GeneratedSurfaces.SOFT_BASE) == null
			&& GeneratedSurfaces.find(t.getDefaultSurfaces(), GeneratedSurfaces.SOFT_BASE) == null)
		{
			Surface base = new Surface();
			base.setName(GeneratedSurfaces.SOFT_BASE);
			data.getSurfaces().add(base);
		}
		// Properties' Ok before it: the snapshots its step keeps (UndoProperties)
		Snapshot propertiesBefore = new Snapshot(data), propertiesAfter = new Snapshot(data);
		String before = state(t);
		BarrierSides.Plan plan = new BarrierSides.Plan();
		plan.typesOnly = true;
		BarrierSides.Change change = new BarrierSides.Change(data.getSegments().get(0), true);
		change.style = "wall";
		change.surface = name;
		change.height = 1.0;
		change.barrierWidth = 1.2;
		plan.changes.add(change);
		File texture = new File(scratch, "tr-tecpro.png");
		texture.delete();
		UndoInterface step = BarrierSides.apply(t, plan);
		String after = state(t);
		check("done: its texture written", texture.isFile(), "it isn't");
		if (!name.equals(data.getSegments().get(0).getRight().getBarrierSurface()) || GeneratedSurfaces.find(data.getSurfaces(), name) == null)
		{
			check("the side given " + name + ", made for the track", false,
				"the side has " + data.getSegments().get(0).getRight().getBarrierSurface() + ", the track " + (GeneratedSurfaces.find(data.getSurfaces(), name) == null ? "hasn't" : "has") + " it");
			return;
		}
		step.undo();
		check("undone: the track as it was, without " + name, state(t).equals(before), missing(t, name));
		check("undone: its texture taken out of the folder", !texture.isFile(), "it's still there");
		step.redo();
		check("redone: the track as it was done, with " + name, state(t).equals(after), missing(t, name));
		check("redone: its texture written again", texture.isFile(), "it isn't");
		step.undo();
		propertiesBefore.restore();
		propertiesAfter.restore();
		step.redo();
		check("Properties' step undone and redone too: the track as it was done, with " + name, state(t).equals(after), missing(t, name));
	}

	private static String missing(LoadedTrack t, String name)
	{
		boolean has = GeneratedSurfaces.find(t.getTrackData().getSurfaces(), name) != null;
		return "the track " + (has ? "has " : "hasn't ") + name + ", the side has " + t.getTrackData().getSegments().get(0).getRight().getBarrierSurface();
	}

	/** An edit kept in a file beside the track (your barrier types): undo and redo put the file back */
	private static void sourceFile() throws Exception
	{
		System.out.println(" An edit kept in a file beside the track (your barrier types):");
		File file = new File(scratch, "barrier_types.json");
		file.delete();
		utils.undo.UndoSourceFile first = new utils.undo.UndoSourceFile(file, "an edit", null);
		Files.write(file.toPath(), "one".getBytes("UTF-8"));
		UndoInterface made = first.finish();
		utils.undo.UndoSourceFile second = new utils.undo.UndoSourceFile(file, "another", null);
		Files.write(file.toPath(), "two".getBytes("UTF-8"));
		UndoInterface changed = second.finish();
		check("an edit that changes nothing isn't a step", new utils.undo.UndoSourceFile(file, "none", null).finish() == null, "it is");
		changed.undo();
		check("the second undone: the file as the first left it", "one".equals(read(file)), "it holds " + read(file));
		made.undo();
		check("the first undone: no file, as before it", !file.isFile(), "it holds " + read(file));
		made.redo();
		changed.redo();
		check("both redone: the file as the second left it", "two".equals(read(file)), "it holds " + read(file));
	}

	/**
	 * The steps kept in files, each with its file's place taken by a folder with a file
	 * in it, which can't be written or deleted: Undo passes the failure on, and the step
	 * stays the one to undo or redo. The background image's step puts its record back
	 * when its picture can't be written.
	 */
	private static void fileFailures() throws Exception
	{
		System.out.println(" A step kept in a file whose file can't be written:");
		utils.Properties.getInstance().setPath(scratch.getPath());

		File types = new File(scratch, "types-blocked.json");
		utils.undo.UndoSourceFile typesStep = new utils.undo.UndoSourceFile(types, "an edit", null);
		Files.write(types.toPath(), "one".getBytes("UTF-8"));
		failing("your barrier types' undo", typesStep.finish(), types, true);
		Undo.clear();
		Undo.add(typesStep);
		Undo.undo();
		Files.write(types.toPath(), "one".getBytes("UTF-8"));
		failing("your barrier types' redo", typesStep, types, false);

		File barriers = new File(scratch, "barriers-blocked.json");
		InvisibleBarriers line = new InvisibleBarriers();
		line.lines.add(new InvisibleBarriers.Line(true, new double[] { 1, 1.001 }, new double[] { 2, 2.001 }));
		failing("the invisible barriers' undo", new UndoInvisibleBarriers(barriers, new InvisibleBarriers(), line, "drawing one", null), barriers,
			true);

		File picture = new File(scratch, "background-blocked.png");
		File record = utils.SourceFolder.file(scratch.getPath(), utils.geo.DataCredits.BACKGROUND_IMAGE);
		utils.SourceFolder.makeFolderOf(record);
		Files.write(picture.toPath(), "old".getBytes("UTF-8"));
		Files.write(record.toPath(), "old record".getBytes("UTF-8"));
		// no editor window: the step fails before it shows the image
		utils.undo.UndoBackgroundImage image = new utils.undo.UndoBackgroundImage(null, picture, "getting a background image");
		Files.write(picture.toPath(), "new".getBytes("UTF-8"));
		Files.write(record.toPath(), "new record".getBytes("UTF-8"));
		failing("the background image's undo", image.finish(), picture, true);
		check("  its record as the image it didn't undo has it", "new record".equals(read(record)), "it holds " + read(record));
		record.delete();
		record.getParentFile().delete();
	}

	/**
	 * Adds the step (undone first for redo), puts a folder with a file in it in the
	 * file's place, and checks the undo or redo fails and the step stays where it was.
	 */
	private static void failing(String what, UndoInterface step, File file, boolean undo) throws Exception
	{
		if (undo)
		{
			Undo.clear();
			Undo.add(step);
		}
		file.delete();
		File inside = new File(file, "in the way");
		file.mkdir();
		inside.createNewFile();
		boolean threw = false;
		try
		{
			if (undo)
				Undo.undo();
			else
				Undo.redo();
		}
		catch (java.io.UncheckedIOException e)
		{
			threw = true;
		}
		check(what + " fails", threw, "it went on as if the file were written");
		check(what + ": still the step to " + (undo ? "undo" : "redo"),
			undo ? Undo.undoStep() == step && !Undo.canRedo() : Undo.redoStep() == step && !Undo.canUndo(), "it was moved");
		inside.delete();
		file.delete();
		Undo.clear();
	}

	private static String read(File file) throws Exception
	{
		return file.isFile() ? new String(Files.readAllBytes(file.toPath()), "UTF-8") : null;
	}

	/**
	 * One of your invisible barriers given a kind, the kind cleared, and the line
	 * moved, each undone and redone, a line the barrier import added in between kept.
	 */
	private static void invisibleBarrierKinds() throws Exception
	{
		System.out.println(" An invisible barrier you drew given a kind, the kind cleared, the line moved:");
		File file = new File(scratch, InvisibleBarriers.SAVED);
		InvisibleBarriers start = new InvisibleBarriers();
		start.lines.add(new InvisibleBarriers.Line(true, new double[] { 1, 1.001 }, new double[] { 2, 2.001 }));
		start.write(file);
		String tyres = Barriers.TYRE_WALL;
		UndoInterface kind = edit(file, l -> l.kind = tyres);
		// the barrier import adds one of its own since
		InvisibleBarriers now = InvisibleBarriers.read(file);
		now.lines.add(new InvisibleBarriers.Line(false, new double[] { 5, 5.001 }, new double[] { 6, 6.001 }));
		now.write(file);
		String yours = "yours 1.001 ", imports = "import's 5.001 null";
		kind.undo();
		lines("kind undone", file, yours + "null", imports);
		kind.redo();
		lines("kind redone", file, yours + tyres, imports);
		UndoInterface clear = edit(file, l -> l.kind = null);
		clear.undo();
		lines("kind cleared, undone", file, yours + tyres, imports);
		clear.redo();
		lines("kind cleared, redone", file, yours + "null", imports);
		clear.undo();
		UndoInterface move = edit(file, l -> l.lat[1] = 1.002);
		move.undo();
		lines("moved, undone", file, yours + tyres, imports);
		move.redo();
		lines("moved, redone", file, "yours 1.002 " + tyres, imports);
	}

	/** changes the first of your lines in the file, as the 2D view's edits do, and returns the edit's undo step */
	private static UndoInterface edit(File file, java.util.function.Consumer<InvisibleBarriers.Line> change) throws Exception
	{
		InvisibleBarriers before = InvisibleBarriers.read(file), now = InvisibleBarriers.read(file);
		for (InvisibleBarriers.Line l : now.lines)
			if (l.yours)
			{
				change.accept(l);
				break;
			}
		now.write(file);
		return new UndoInvisibleBarriers(file, before, InvisibleBarriers.read(file), "an edit", null);
	}

	private static void lines(String what, File file, String... expected) throws Exception
	{
		TreeSet<String> have = new TreeSet<String>();
		for (InvisibleBarriers.Line l : InvisibleBarriers.read(file).lines)
			have.add((l.yours ? "yours " : "import's ") + l.lat[1] + " " + l.kind);
		TreeSet<String> want = new TreeSet<String>(Arrays.asList(expected));
		check(what + ": " + want, have.equals(want), "the file has " + have);
	}
}
