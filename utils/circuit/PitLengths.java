package utils.circuit;

/**
 * Where Add Pits using lengths puts the pit segments, as lengths along the track:
 * the entry, then the pits (the pit lane from the pit start to the pit end, the
 * buildings in it), then the exit. They're kept as given, so they can come from
 * Properties > Pits or from elsewhere, and are checked and placed along a track of
 * a given length without a window.
 */
public class PitLengths
{
	/** how long the entry is, from where it leaves the track to the pit start, m */
	public final double	entryLength;
	/** whether the pits are centered on the start line: then their offset is half their length before it */
	public final boolean	centered;
	/** where the pits start from the start line, m, before it when less than 0; not used when centered */
	public final double	pitsOffset;
	/** how long the pits are, from the pit start to the pit end, m */
	public final double	pitsLength;
	/** where the buildings start from the pit start, m (Speed Dreams and CSR: TORCS has none) */
	public final double	buildingsOffset;
	/** how many pits the buildings have (Speed Dreams and CSR: TORCS fills the pits); Integer.MAX_VALUE when none was given */
	public final int	pitCount;
	/** how long the exit is, from the pit end to where it joins the track, m */
	public final double	exitLength;

	/**
	 * The lengths, as given.
	 *
	 * @param entryLength how long the entry is, m
	 * @param centered whether the pits are centered on the start line
	 * @param pitsOffset where the pits start from the start line, m (not used when centered)
	 * @param pitsLength how long the pits are, m
	 * @param buildingsOffset where the buildings start from the pit start, m
	 * @param pitCount how many pits the buildings have, Integer.MAX_VALUE for none given
	 * @param exitLength how long the exit is, m
	 */
	public PitLengths(double entryLength, boolean centered, double pitsOffset, double pitsLength, double buildingsOffset,
		int pitCount, double exitLength)
	{
		this.entryLength = entryLength;
		this.centered = centered;
		this.pitsOffset = pitsOffset;
		this.pitsLength = pitsLength;
		this.buildingsOffset = buildingsOffset;
		this.pitCount = pitCount;
		this.exitLength = exitLength;
	}

	/**
	 * Where the pits start: centered on the start line, half their length before it.
	 *
	 * @return where the pits start from the start line, m: before it when less than 0
	 */
	public double offset()
	{
		return centered ? -pitsLength / 2 : pitsOffset;
	}

	/**
	 * Where the buildings start: for TORCS, which has none, at the pit start.
	 *
	 * @param torcs whether the game is TORCS
	 * @return where the buildings start from the pit start, m
	 */
	public double buildings(boolean torcs)
	{
		return torcs ? 0 : buildingsOffset;
	}

	/**
	 * How many pits there are: TORCS fills the pits with as many as fit.
	 *
	 * @param torcs whether the game is TORCS
	 * @param pitLength how long a pit is, m
	 * @return how many pits there are
	 */
	public int count(boolean torcs, double pitLength)
	{
		if (!torcs)
			return pitCount;
		return pitsLength > 0 ? (int) Math.floor(pitsLength / pitLength + 1e-6) : 0;
	}

	/**
	 * What's wrong with the lengths, the first problem found, as the pits dialog
	 * says it: a length that isn't more than 0, pits that don't fit the track, or
	 * buildings that don't fit the pits.
	 *
	 * @param torcs whether the game is TORCS
	 * @param pitLength how long a pit is, m
	 * @param trackLength how long the track is, m
	 * @return the problem, without a full stop, or null when there's none
	 */
	public String problem(boolean torcs, double pitLength, double trackLength)
	{
		double offset = offset();
		double buildings = buildings(torcs);
		int count = count(torcs, pitLength);
		if (!(entryLength > 0))
			return "Entry Length has to be more than 0";
		if (!(pitsLength > 0))
			return "Pits Length has to be more than 0";
		if (Double.isNaN(offset))
			return "Pits Offset has to be a number";
		if (!(exitLength > 0))
			return "Exit Length has to be more than 0";
		if (!(buildings >= 0))
			return "Buildings Offset can't be less than 0";
		if (torcs && count < 1)
			return "Pits Length has to be at least one pit long (" + meters(pitLength) + " m)";
		if (torcs && pitsLength - count * pitLength > 0.01)
			return String.format("TORCS fills the pits with pits from the pit start to the pit end, so Pits Length has to be "
				+ "a whole number of pits: %s or %s m", meters(count * pitLength), meters((count + 1) * pitLength));
		if (count == Integer.MAX_VALUE || count < 1)
			return "Number of Pits has to be 1 or more";
		if (entryLength + pitsLength + exitLength > trackLength - 0.01)
			return String.format("The entry, pits and exit are %s m long, but the track is only %s m long",
				meters(entryLength + pitsLength + exitLength), meters(trackLength));
		if (!torcs && buildings + count * pitLength > pitsLength - 0.01)
			return String.format("The buildings end %s m from the pit start (Buildings Offset and %d pits of %s m), "
				+ "but they have to end before the pits do, at %s m: the stop buildings segment comes after them, in the pits",
				meters(buildings + count * pitLength), count, meters(pitLength), meters(pitsLength));
		return null;
	}

	/**
	 * Where the lengths put the pits' parts along the track, for lengths that have
	 * no problem.
	 *
	 * @param torcs whether the game is TORCS
	 * @param pitLength how long a pit is, m
	 * @param trackLength how long the track is, m
	 * @return where the pits' parts start and end along the track, from the start
	 *         line
	 */
	public Positions positions(boolean torcs, double pitLength, double trackLength)
	{
		double offset = offset();
		double buildings = buildings(torcs);
		int count = count(torcs, pitLength);
		return new Positions(wrap(offset - entryLength, trackLength), wrap(offset, trackLength),
			wrap(offset + buildings, trackLength), wrap(offset + buildings + count * pitLength, trackLength),
			wrap(offset + pitsLength, trackLength), wrap(offset + pitsLength + exitLength, trackLength), count);
	}

	/**
	 * Where the start line is in the pits, when the pit boxes after it wouldn't
	 * line up with the pits: trackgen starts the pit side's texture again at the
	 * line, so they only do when it's a whole number of pits from the first pit (of
	 * the buildings; of the pits in TORCS). The buildings (the pits in TORCS) can be
	 * moved earlier or later by what's left over, whichever moves them less and
	 * still fits: the buildings in the pits, before the pit end.
	 *
	 * @param positions where the lengths put the pits' parts (positions)
	 * @param torcs whether the game is TORCS
	 * @param pitLength how long a pit is, m
	 * @param trackLength how long the track is, m
	 * @return where the line is, and how far to move the buildings (the pits in
	 *         TORCS); null when the line isn't in the pits or the boxes line up
	 */
	public LineUp lineUp(Positions positions, boolean torcs, double pitLength, double trackLength)
	{
		// the first pit, and how far the start line is from it
		double first = torcs ? positions.pitStart : positions.buildingsStart;
		double toLine = first == 0 ? 0 : trackLength - first;
		double rest = toLine % pitLength;
		if (toLine >= positions.count * pitLength - 0.005 || rest < 0.005 || pitLength - rest < 0.005)
			return null;

		// earlier or later, whichever moves them less and still fits
		double earlier = pitLength - rest, later = rest;
		double buildings = buildings(torcs);
		boolean canEarlier = torcs || buildings - earlier >= -0.005;
		boolean canLater = torcs || buildings + later + positions.count * pitLength <= pitsLength - 0.01;
		double shift = canLater && (later <= earlier || !canEarlier) ? later : canEarlier ? -earlier : Double.NaN;
		return new LineUp(toLine, rest, shift);
	}

	/** Where the start line is in the pits, when the pit boxes after it wouldn't line up (lineUp) */
	public static class LineUp
	{
		/** how far the start line is from the first pit, m */
		public final double	toLine;
		/** how far it is past a whole number of pits, m */
		public final double	rest;
		/** how far to move the buildings (the pits in TORCS) so it's a whole number of pits, m: earlier when less than 0; NaN when they can't move either way */
		public final double	shift;

		/**
		 * Where the line is.
		 *
		 * @param toLine how far the start line is from the first pit, m
		 * @param rest how far it is past a whole number of pits, m
		 * @param shift how far to move the buildings, m, or NaN
		 */
		private LineUp(double toLine, double rest, double shift)
		{
			this.toLine = toLine;
			this.rest = rest;
			this.shift = shift;
		}
	}

	/** Where the pits' parts start and end, along the track from the start line, m */
	public static class Positions
	{
		/** where the entry starts */
		public final double	entryStart;
		/** where the pits start */
		public final double	pitStart;
		/** where the buildings start */
		public final double	buildingsStart;
		/** where the buildings end */
		public final double	buildingsEnd;
		/** where the pits end */
		public final double	pitEnd;
		/** where the exit ends */
		public final double	exitEnd;
		/** how many pits there are */
		public final int	count;

		/**
		 * Where the parts are, as worked out.
		 *
		 * @param entryStart where the entry starts
		 * @param pitStart where the pits start
		 * @param buildingsStart where the buildings start
		 * @param buildingsEnd where the buildings end
		 * @param pitEnd where the pits end
		 * @param exitEnd where the exit ends
		 * @param count how many pits there are
		 */
		private Positions(double entryStart, double pitStart, double buildingsStart, double buildingsEnd, double pitEnd,
			double exitEnd, int count)
		{
			this.entryStart = entryStart;
			this.pitStart = pitStart;
			this.buildingsStart = buildingsStart;
			this.buildingsEnd = buildingsEnd;
			this.pitEnd = pitEnd;
			this.exitEnd = exitEnd;
			this.count = count;
		}

		/**
		 * The same parts measured another way along the track (as the game drives it,
		 * say, which isn't as long as its segments' formula lengths where it has
		 * spirals).
		 *
		 * @param to gives a place in the other measure, from 0 to less than the
		 *        track's length in it
		 * @return where the parts are in it
		 */
		public Positions converted(java.util.function.DoubleUnaryOperator to)
		{
			return new Positions(to.applyAsDouble(entryStart), to.applyAsDouble(pitStart), to.applyAsDouble(buildingsStart),
				to.applyAsDouble(buildingsEnd), to.applyAsDouble(pitEnd), to.applyAsDouble(exitEnd), count);
		}
	}

	/**
	 * A distance brought round the lap: from the start line to less than the
	 * track's length.
	 *
	 * @param at a distance along the track from the start line, m: before it when
	 *        less than 0, round it again when more than the track's length
	 * @param trackLength how long the track is, m
	 * @return the distance along the track, from 0 to less than its length: within
	 *         5 mm of its length is 0, the start line
	 */
	public static double wrap(double at, double trackLength)
	{
		double wrapped = (at % trackLength + trackLength) % trackLength;
		return wrapped > trackLength - 0.005 ? 0 : wrapped;
	}

	/**
	 * A length as the problems give it.
	 *
	 * @param value the length, m
	 * @return the value without trailing zeros, to the cm
	 */
	private static String meters(double value)
	{
		String text = String.format(java.util.Locale.US, "%.2f", value);
		if (text.contains("."))
			text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
		return "-0".equals(text) ? "0" : text;
	}
}
