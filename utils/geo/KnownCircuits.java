package utils.geo;

import java.util.Locale;

/**
 * About where the TUM racetrack database's circuits are, to start the map there
 * and search for their raceways: near the middle of each circuit, close enough
 * for the raceway search's radius. Named as the database's files are.
 */
public final class KnownCircuits
{
	/** file name, circuit, latitude, longitude */
	private static final Object[][]	CIRCUITS	= {
		{ "Austin", "Circuit of the Americas", 30.1328, -97.6411 },
		{ "BrandsHatch", "Brands Hatch", 51.3569, 0.2631 },
		{ "Budapest", "Hungaroring", 47.5789, 19.2486 },
		{ "Catalunya", "Circuit de Barcelona-Catalunya", 41.5700, 2.2611 },
		{ "Hockenheim", "Hockenheimring", 49.3278, 8.5656 },
		{ "IMS", "Indianapolis Motor Speedway", 39.7950, -86.2347 },
		{ "Melbourne", "Albert Park", -37.8497, 144.9680 },
		{ "MexicoCity", "Aut\u00f3dromo Hermanos Rodr\u00edguez", 19.4042, -99.0907 },
		{ "Montreal", "Circuit Gilles Villeneuve", 45.5000, -73.5228 },
		{ "Monza", "Monza", 45.6156, 9.2811 },
		{ "Norisring", "Norisring", 49.4306, 11.1236 },
		{ "Nuerburgring", "N\u00fcrburgring", 50.3356, 6.9475 },
		{ "Oschersleben", "Motorsport Arena Oschersleben", 52.0275, 11.2797 },
		{ "Sakhir", "Bahrain International Circuit", 26.0325, 50.5106 },
		{ "SaoPaulo", "Interlagos", -23.7036, -46.6997 },
		{ "Sepang", "Sepang International Circuit", 2.7608, 101.7382 },
		{ "Shanghai", "Shanghai International Circuit", 31.3389, 121.2197 },
		{ "Silverstone", "Silverstone", 52.0786, -1.0169 },
		{ "Sochi", "Sochi Autodrom", 43.4057, 39.9578 },
		{ "Spa", "Spa-Francorchamps", 50.4372, 5.9714 },
		{ "Spielberg", "Red Bull Ring", 47.2197, 14.7647 },
		{ "Suzuka", "Suzuka", 34.8431, 136.5410 },
		{ "YasMarina", "Yas Marina", 24.4672, 54.6031 },
		{ "Zandvoort", "Zandvoort", 52.3888, 4.5409 } };

	private KnownCircuits()
	{
	}

	public static int count()
	{
		return CIRCUITS.length;
	}

	public static String file(int i)
	{
		return (String) CIRCUITS[i][0];
	}

	public static String name(int i)
	{
		return (String) CIRCUITS[i][1];
	}

	public static double latitude(int i)
	{
		return (Double) CIRCUITS[i][2];
	}

	public static double longitude(int i)
	{
		return (Double) CIRCUITS[i][3];
	}

	/** @return the circuit whose file the name starts with (case ignored), or -1 */
	public static int forFile(String fileName)
	{
		String name = fileName.toLowerCase(Locale.ROOT);
		int best = -1;
		for (int i = 0; i < CIRCUITS.length; i++)
		{
			String f = file(i).toLowerCase(Locale.ROOT);
			if (name.startsWith(f) && (best < 0 || f.length() > file(best).length()))
				best = i;
		}
		return best;
	}
}
