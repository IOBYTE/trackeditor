package utils.circuit;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Random;
import java.util.Vector;

import javax.imageio.ImageIO;

import utils.check.TrackContext;

/**
 * The surfaces the track editor makes when a barrier needs one the game doesn't
 * have: the tire walls more than a row deep (TyreWalls), and the soft barriers
 * OpenStreetMap's barriers can be (utils.geo.Barriers.softKind): Tecpro, SAFER and
 * plastic barriers. Each is a copy of the game's tire-wall (its physics: a soft
 * barrier's), else its wall, with a texture of its own written to the track's
 * folder and a comment saying what it is. A texture is laid out as trackgen lays a
 * wall's out (see TyreWalls): its middle third the barrier's top, the thirds either
 * side its two faces, each drawn the same way up and down (which face is the
 * track's, and which way up, depends on the side), 2 m along the barrier across
 * its width.
 */
public final class GeneratedSurfaces
{
	/** the soft barriers' surfaces (utils.geo.Barriers.profile) */
	public static final String	TECPRO	= "tecpro-barrier", SAFER = "safer-barrier", PLASTIC = "plastic-barrier";
	/** the game's surface a soft barrier's is copied from, else the wall's */
	static final String			SOFT_BASE	= "tire-wall", WALL = "wall";
	/** a texture's size, pixels: 2 m along the barrier (the game's tire-wall's texture size) */
	static final int			SIZE		= 256;

	private GeneratedSurfaces()
	{
	}

	/**
	 * @return the surface to use for one planned: the track's or the game's when it has
	 *         it, else the editor's made for the track (a tire wall more than a row deep,
	 *         a Tecpro, SAFER or plastic barrier) with its texture in the track's folder
	 *         (Properties' path); the game's wall (tire-wall for a tire wall) when it
	 *         can't be made; any other as it is
	 */
	public static String ensure(TrackContext trackContext, String name)
	{
		if (name == null)
			return null;
		Surface own = find(trackContext.getTrackData().getSurfaces(), name);
		if (own != null)
		{
			// the editor's, its texture gone (the track copied without it): made again
			rewrite(trackContext, utils.Properties.getInstance().getPath(), own);
			return name;
		}
		if (find(trackContext.getDefaultSurfaces(), name) != null)
			return name;
		if (name.startsWith(TyreWalls.BASE + "-"))
			return TyreWalls.ensure(trackContext, name);
		if (name.equals(TECPRO) || name.equals(SAFER) || name.equals(PLASTIC))
			return soft(trackContext, utils.Properties.getInstance().getPath(), name);
		return name;
	}

	/**
	 * As ensure(trackContext, name), also adding to made the surface it made for the
	 * track, when it made one, and to written its texture, when the track's folder
	 * didn't have that file before: for the undo step that takes them out again
	 * (BarrierSides' Values.Step). Else undoing and redoing other steps can leave a
	 * side naming a surface the track doesn't have (Properties' undo puts back the
	 * surfaces as they were before it), and an undo leaves a texture nothing uses.
	 */
	public static String ensure(TrackContext trackContext, String name, java.util.List<Surface> made, java.util.List<String> written)
	{
		Vector<Surface> surfaces = trackContext.getTrackData().getSurfaces();
		int had = surfaces.size();
		String path = utils.Properties.getInstance().getPath();
		String texture = textureOf(name);
		boolean there = texture == null || path == null || new File(path, texture).isFile();
		String surface = ensure(trackContext, name);
		for (int i = had; i < surfaces.size(); i++)
		{
			made.add(surfaces.get(i));
			if (!there && texture.equals(surfaces.get(i).getTextureName()) && new File(path, texture).isFile())
				written.add(texture);
		}
		return surface;
	}

	/** @return the texture the editor's surface of that name has (tr-tecpro.png, tr-tirewall-3-rows.png), or null for any other */
	static String textureOf(String name)
	{
		if (name == null)
			return null;
		switch (name)
		{
		case TECPRO:
			return "tr-tecpro.png";
		case SAFER:
			return "tr-safer.png";
		case PLASTIC:
			return "tr-plastic-barrier.png";
		default:
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(TyreWalls.BASE) + "-(\\d+)-rows").matcher(name);
			return m.matches() ? TyreWalls.textureName(Integer.parseInt(m.group(1))) : null;
		}
	}

	/**
	 * Writes a surface's texture to the track's folder again when it's one the editor
	 * makes (a tire wall's rows, a soft barrier's: its own texture name) and the file
	 * isn't there; nothing otherwise, or when it can't be.
	 */
	static void rewrite(TrackContext trackContext, String trackPath, Surface surface)
	{
		String texture = surface.getTextureName();
		if (trackPath == null || texture == null || new File(trackPath, texture).isFile())
			return;
		BufferedImage image = null;
		switch (surface.getName())
		{
		case TECPRO:
			image = texture.equals("tr-tecpro.png") ? tecpro() : null;
			break;
		case SAFER:
			image = texture.equals("tr-safer.png") ? safer() : null;
			break;
		case PLASTIC:
			image = texture.equals("tr-plastic-barrier.png") ? plastic() : null;
			break;
		default:
			image = TyreWalls.texture(trackContext, trackPath, surface.getName(), texture);
		}
		if (image == null)
			return;
		try
		{
			ImageIO.write(image, "png", new File(trackPath, texture));
		}
		catch (IOException | RuntimeException e)
		{
			// the checker reports it missing
		}
	}

	/** @return the soft barrier's surface, made: see ensure; the game's wall when it can't be */
	static String soft(TrackContext trackContext, String trackPath, String name)
	{
		Vector<Surface> surfaces = trackContext.getTrackData().getSurfaces();
		Surface base = find(surfaces, SOFT_BASE);
		if (base == null)
			base = find(trackContext.getDefaultSurfaces(), SOFT_BASE);
		if (base == null)
			base = find(trackContext.getDefaultSurfaces(), WALL);
		if (base == null || trackPath == null)
			return WALL;
		String texture;
		String comment;
		BufferedImage image;
		Color main, other;
		switch (name)
		{
		case TECPRO:
			texture = "tr-tecpro.png";
			image = tecpro();
			main = TECPRO_RED;
			other = TECPRO_BLUE;
			comment = "Tecpro barrier: interlocking blocks of high-density polyethylene filled with foam, red and blue, about 1 m each, as in Formula 1 and karting"
				+ " (made by the track editor: its texture's faces show the blocks' sides, its top, the middle third, their lids; its physics copied from "
				+ base.getName() + ")";
			break;
		case SAFER:
			texture = "tr-safer.png";
			image = safer();
			main = SAFER_STEEL;
			other = SAFER_CONCRETE;
			comment = "SAFER barrier (a soft wall): steel tubes backed by foam on a concrete wall, as on ovals"
				+ " (made by the track editor: its texture's faces show the steel tubes, its top, the middle third, the wall's concrete; its physics copied from "
				+ base.getName() + ")";
			break;
		default:
			texture = "tr-plastic-barrier.png";
			image = plastic();
			main = PLASTIC_RED;
			other = PLASTIC_WHITE;
			comment = "Plastic barrier: hollow plastic segments filled with water and pinned together, red and white, about 1 m each, as on temporary circuits"
				+ " (made by the track editor: its texture's faces show the segments' sides, its top, the middle third, their filler caps; its physics copied from "
				+ base.getName() + ")";
			break;
		}
		try
		{
			if (!ImageIO.write(image, "png", new File(trackPath, texture)))
				return WALL;
		}
		catch (IOException | RuntimeException e)
		{
			return WALL;
		}
		Surface surface = base.copy();
		surface.setName(name);
		surface.setComment(comment);
		surface.setTextureName(texture);
		surface.setColorR1(main.getRed() / 255.0);
		surface.setColorG1(main.getGreen() / 255.0);
		surface.setColorB1(main.getBlue() / 255.0);
		surface.setColorR2(other.getRed() / 255.0);
		surface.setColorG2(other.getGreen() / 255.0);
		surface.setColorB2(other.getBlue() / 255.0);
		surfaces.add(surface);
		return name;
	}

	/** @return the surface of that name, or null */
	static Surface find(Vector<Surface> surfaces, String name)
	{
		if (surfaces != null)
			for (Surface s : surfaces)
				if (s != null && name.equals(s.getName()))
					return s;
		return null;
	}

	static final Color	TECPRO_RED		= new Color(196, 32, 36), TECPRO_BLUE = new Color(28, 72, 178);
	static final Color	SAFER_STEEL		= new Color(206, 209, 213), SAFER_CONCRETE = new Color(150, 148, 142);
	static final Color	PLASTIC_RED		= new Color(214, 38, 40), PLASTIC_WHITE = new Color(236, 236, 232);

	/** the rows of a texture's thirds: [face, top, face], each [first, last + 1] */
	private static int[][] thirds()
	{
		int top = SIZE / 3, bottom = (2 * SIZE + 2) / 3;
		return new int[][] { { 0, top }, { top, bottom }, { bottom, SIZE } };
	}

	/** @return a color lightened (f > 0) or darkened (f < 0), f from -1 to 1 */
	private static Color shade(Color c, double f)
	{
		double t = f >= 0 ? 255 : 0, k = Math.abs(f);
		return new Color((int) Math.round(c.getRed() + (t - c.getRed()) * k), (int) Math.round(c.getGreen() + (t - c.getGreen()) * k),
			(int) Math.round(c.getBlue() + (t - c.getBlue()) * k));
	}

	/** @return how far a row is from its band's middle, 0 there to 1 at its edges (a face shaded the same way up and down) */
	private static double fromMiddle(int y, int[] band)
	{
		double mid = (band[0] + band[1] - 1) / 2.0, half = (band[1] - band[0]) / 2.0;
		return Math.min(1, Math.abs(y - mid) / half);
	}

	/** Adds a little grain, the same every time (seeded) */
	private static void grain(BufferedImage image, long seed, int amount)
	{
		Random random = new Random(seed);
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
			{
				int rgb = image.getRGB(x, y), d = random.nextInt(2 * amount + 1) - amount;
				int r = Math.max(0, Math.min(255, (rgb >> 16 & 255) + d)), g = Math.max(0, Math.min(255, (rgb >> 8 & 255) + d)),
					b = Math.max(0, Math.min(255, (rgb & 255) + d));
				image.setRGB(x, y, r << 16 | g << 8 | b);
			}
	}

	private static Graphics2D graphics(BufferedImage image)
	{
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		return g;
	}

	/**
	 * @return a Tecpro barrier's texture: two blocks, red then blue, each half its
	 *         width (1 m); their sides rounded at the top and bottom, two moulded ribs
	 *         along them and the joints' straps; their lids on top, a rim round each
	 */
	static BufferedImage tecpro()
	{
		BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
		int[][] t = thirds();
		int block = SIZE / 2;
		for (int y = 0; y < SIZE; y++)
			for (int x = 0; x < SIZE; x++)
			{
				Color c = x < block ? TECPRO_RED : TECPRO_BLUE;
				boolean top = y >= t[1][0] && y < t[1][1];
				int[] band = top ? t[1] : y < t[0][1] ? t[0] : t[2];
				double m = fromMiddle(y, band);
				// rounded: lighter in the middle, darker at the edges
				Color s = top ? shade(c, 0.18 - 0.25 * m * m) : shade(c, 0.12 - 0.45 * m * m);
				// the sides' two ribs, a third of the way in from each edge
				if (!top && Math.abs(m - 0.45) < 0.06)
					s = shade(s, 0.22);
				image.setRGB(x, y, s.getRGB());
			}
		Graphics2D g = graphics(image);
		try
		{
			for (int b = 0; b < 2; b++)
			{
				int x0 = b * block;
				// the joint between blocks: a dark gap, and the strap across it on each face
				g.setColor(new Color(24, 24, 26));
				g.fillRect(x0, 0, 3, SIZE);
				g.fillRect(x0 + block - 3, 0, 3, SIZE);
				for (int[] band : new int[][] { t[0], t[2] })
				{
					int h = band[1] - band[0], strap = h / 6;
					g.setColor(new Color(60, 60, 64));
					g.fillRect(x0 + block - 10, band[0] + strap, 20, strap);
					g.fillRect(x0 + block - 10, band[1] - 2 * strap, 20, strap);
				}
				// the lid's rim on top
				g.setColor(shade(b == 0 ? TECPRO_RED : TECPRO_BLUE, -0.35));
				int inset = 10;
				g.setStroke(new java.awt.BasicStroke(3f));
				g.drawRoundRect(x0 + inset, t[1][0] + inset, block - 2 * inset, t[1][1] - t[1][0] - 2 * inset, 18, 18);
			}
		}
		finally
		{
			g.dispose();
		}
		grain(image, 11, 5);
		return image;
	}

	/**
	 * @return a SAFER barrier's texture: its faces four steel tubes along it, the
	 *         joints a metre apart with their bolts; its top the concrete wall's, a
	 *         strip of steel at each edge
	 */
	static BufferedImage safer()
	{
		BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
		int[][] t = thirds();
		for (int y = 0; y < SIZE; y++)
			for (int x = 0; x < SIZE; x++)
			{
				boolean top = y >= t[1][0] && y < t[1][1];
				Color s;
				if (top)
				{
					int edge = Math.min(y - t[1][0], t[1][1] - 1 - y);
					s = edge < 6 ? shade(SAFER_STEEL, -0.15) : SAFER_CONCRETE;
				}
				else
				{
					int[] band = y < t[0][1] ? t[0] : t[2];
					int h = band[1] - band[0];
					// four tubes, each a fifth of the face with a gap between: rounded, lit across their middle
					double pos = (y - band[0]) / (double) h * 4;
					int tube = (int) pos;
					double in = pos - tube;
					if (in < 0.12 || in > 0.88)
						s = shade(SAFER_STEEL, -0.55);
					else
					{
						double r = Math.abs(in - 0.5) / 0.38;
						s = shade(SAFER_STEEL, 0.15 - 0.5 * r * r);
					}
				}
				image.setRGB(x, y, s.getRGB());
			}
		Graphics2D g = graphics(image);
		try
		{
			for (int[] band : new int[][] { t[0], t[2] })
				for (int j = 0; j < 2; j++)
				{
					int x0 = j * SIZE / 2;
					g.setColor(new Color(70, 72, 76));
					g.fillRect(x0, band[0], 2, band[1] - band[0]);
					g.setColor(new Color(90, 92, 96));
					for (int k = 0; k < 4; k++)
					{
						int cy = band[0] + (int) Math.round((k + 0.5) * (band[1] - band[0]) / 4.0);
						g.fillOval(x0 + 4, cy - 2, 5, 5);
						g.fillOval(x0 + SIZE / 2 - 9, cy - 2, 5, 5);
					}
				}
		}
		finally
		{
			g.dispose();
		}
		grain(image, 23, 4);
		return image;
	}

	/**
	 * @return a plastic barrier's texture: two segments, red then white, each half
	 *         its width (1 m); their sides moulded with a waist and two ribs, the pinned
	 *         knuckles at the joints; their filler caps on top
	 */
	static BufferedImage plastic()
	{
		BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
		int[][] t = thirds();
		int segment = SIZE / 2;
		for (int y = 0; y < SIZE; y++)
			for (int x = 0; x < SIZE; x++)
			{
				Color c = x < segment ? PLASTIC_RED : PLASTIC_WHITE;
				boolean top = y >= t[1][0] && y < t[1][1];
				int[] band = top ? t[1] : y < t[0][1] ? t[0] : t[2];
				double m = fromMiddle(y, band);
				// rounded along its length too: darker towards each end
				double along = Math.abs((x % segment) - segment / 2.0) / (segment / 2.0);
				Color s = shade(c, 0.08 - 0.3 * m * m - 0.18 * along * along * along);
				if (!top && Math.abs(m - 0.6) < 0.05)
					s = shade(s, -0.18);
				image.setRGB(x, y, s.getRGB());
			}
		Graphics2D g = graphics(image);
		try
		{
			for (int b = 0; b < 2; b++)
			{
				int x0 = b * segment;
				g.setColor(new Color(40, 40, 40));
				g.fillRect(x0, 0, 2, SIZE);
				// the knuckles the pins go through, on each face
				for (int[] band : new int[][] { t[0], t[2] })
				{
					int h = band[1] - band[0];
					g.setColor(shade(b == 0 ? PLASTIC_WHITE : PLASTIC_RED, -0.2));
					g.fillRoundRect(x0 - 5, band[0] + h / 4, 10, h / 2, 6, 6);
				}
				// the filler cap on top
				int cx = x0 + segment / 2, cy = (t[1][0] + t[1][1]) / 2, r = (t[1][1] - t[1][0]) / 5;
				g.setColor(new Color(50, 50, 52));
				g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
				g.setColor(shade(b == 0 ? PLASTIC_RED : PLASTIC_WHITE, -0.1));
				g.fillOval(cx - r + 4, cy - r + 4, 2 * r - 8, 2 * r - 8);
			}
		}
		finally
		{
			g.dispose();
		}
		grain(image, 37, 4);
		return image;
	}
}
