package utils.circuit;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Vector;

import javax.imageio.ImageIO;

import utils.check.TrackContext;

/**
 * Tire walls more than one row of tires deep. The game's tire wall (the default
 * surface tire-wall, texture tr-tirewall.png) is one row: the texture's middle
 * third, which trackgen stretches across a wall's top whatever its width (its
 * faces are the thirds either side, v 0 to 0.33 and 0.66 to 1), shows one row of
 * tires about 1 m across (two to the texture's 2 m). A wider wall gets a surface
 * of its own, made from tire-wall: a copy of it whose texture's middle third shows
 * that many rows, staggered as tires are stacked (each row half a tire along from
 * the one before), its faces as they were. The texture is written to the track's
 * folder, and the surface added to the track's surfaces with a comment saying
 * what it is.
 */
public final class TyreWalls
{
	/** the game's tire wall surface: one row */
	public static final String	BASE		= "tire-wall";
	/** how far apart staggered rows of tires 1 m across are, m: the rows a wall's width holds (rows) */
	static final double			ROW			= 0.87;
	/** the most rows a tire wall gets */
	static final int			MAX_ROWS	= 6;

	private TyreWalls()
	{
	}

	/** @return how many rows of tires a tire wall as wide as that is (m) holds: 1 for none given */
	public static int rows(double width)
	{
		if (!(width > 0))
			return 1;
		return (int) Math.max(1, Math.min(MAX_ROWS, Math.round(width / ROW)));
	}

	/** @return the surface for a tire wall that many rows deep: tire-wall for one, else tire-wall-3-rows and so on */
	public static String surfaceName(int rows)
	{
		return rows <= 1 ? BASE : BASE + "-" + rows + "-rows";
	}

	/** @return the texture of that surface's (tr-tirewall-3-rows.png) */
	static String textureName(int rows)
	{
		return "tr-tirewall-" + rows + "-rows.png";
	}

	/**
	 * Makes sure the track has the surface for a tire wall that many rows deep: when
	 * it hasn't, it's made from tire-wall (the track's own, else the default) and its
	 * texture written to the track's folder.
	 *
	 * @param trackPath the track's folder; null when it has none yet
	 * @return the surface to use: that one, or tire-wall when it couldn't be made (no
	 *         folder, no tire-wall or its texture, the texture not written)
	 */
	public static String surface(TrackContext trackContext, String trackPath, int rows)
	{
		String name = surfaceName(rows);
		if (rows <= 1)
			return name;
		Vector<Surface> surfaces = trackContext.getTrackData().getSurfaces();
		if (find(surfaces, name) != null)
			return name;
		Surface base = find(surfaces, BASE);
		if (base == null)
			base = find(trackContext.getDefaultSurfaces(), BASE);
		if (base == null || base.getTextureName() == null || trackPath == null)
			return BASE;
		File texture = texture(trackContext, trackPath, base.getTextureName());
		if (texture == null)
			return BASE;
		try
		{
			BufferedImage image = ImageIO.read(texture);
			if (image == null)
				return BASE;
			File out = new File(trackPath, textureName(rows));
			if (!ImageIO.write(staggered(image, rows), "png", out))
				return BASE;
		}
		catch (IOException | RuntimeException e)
		{
			return BASE;
		}
		Surface surface = base.copy();
		surface.setName(name);
		surface.setTextureName(textureName(rows));
		surface.setComment(String.format(Locale.US,
			"Tire wall %d rows of tires deep, staggered, for walls about %.1f m wide (made by the track editor from %s: its texture's top, the middle third, shows %d rows; its faces are %s's)",
			rows, rows * ROW, BASE, rows, BASE));
		surfaces.add(surface);
		return name;
	}

	/**
	 * @return the surface to use for one planned: a tire wall's of more than a row
	 *         (tire-wall-3-rows) made when the track hasn't it (surface, in the track's
	 *         folder, Properties' path), else tire-wall; any other as it is
	 */
	public static String ensure(TrackContext trackContext, String name)
	{
		java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(BASE) + "-(\\d+)-rows").matcher(name);
		if (!m.matches())
			return name;
		return surface(trackContext, utils.Properties.getInstance().getPath(), Integer.parseInt(m.group(1)));
	}

	/**
	 * @return the texture a tire wall's surface of more than a row (its name, as
	 *         surfaceName makes it, and its texture's, as textureName) has, made again from
	 *         tire-wall's; null for any other or when tire-wall's texture isn't found
	 */
	static BufferedImage texture(TrackContext trackContext, String trackPath, String name, String textureName)
	{
		java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(BASE) + "-(\\d+)-rows").matcher(name);
		if (!m.matches() || !textureName.equals(textureName(Integer.parseInt(m.group(1)))))
			return null;
		Surface base = find(trackContext.getTrackData().getSurfaces(), BASE);
		if (base == null)
			base = find(trackContext.getDefaultSurfaces(), BASE);
		File file = base == null || base.getTextureName() == null ? null : texture(trackContext, trackPath, base.getTextureName());
		try
		{
			BufferedImage image = file == null ? null : ImageIO.read(file);
			return image == null ? null : staggered(image, Integer.parseInt(m.group(1)));
		}
		catch (IOException | RuntimeException e)
		{
			return null;
		}
	}

	/** @return the surface of that name, or null */
	private static Surface find(Vector<Surface> surfaces, String name)
	{
		if (surfaces != null)
			for (Surface s : surfaces)
				if (s != null && name.equals(s.getName()))
					return s;
		return null;
	}

	/** @return the texture's file: in the track's folder, else the game's textures; null when it's in neither */
	private static File texture(TrackContext trackContext, String trackPath, String name)
	{
		File own = new File(trackPath, name);
		if (own.isFile())
			return own;
		String data = trackContext.getDataDirectory();
		if (data == null)
			return null;
		File game = new File(new File(new File(data, "data"), "textures"), name);
		return game.isFile() ? game : null;
	}

	/**
	 * @return the tire wall's texture with its middle third (the wall's top: one row
	 *         of tires, two to the texture's width) showing that many rows, each half a
	 *         tire (a quarter of the texture) along from the one before; the thirds
	 *         either side (its faces) as they are
	 */
	static BufferedImage staggered(BufferedImage image, int rows)
	{
		int w = image.getWidth(), h = image.getHeight();
		BufferedImage out = new BufferedImage(w, h, image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g = out.createGraphics();
		try
		{
			g.drawImage(image, 0, 0, null);
			int top = h / 3, bottom = (2 * h + 2) / 3;
			BufferedImage band = image.getSubimage(0, top, w, bottom - top);
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			for (int k = 0; k < rows; k++)
			{
				int y0 = top + (int) Math.round(k * (bottom - top) / (double) rows), y1 = top + (int) Math.round((k + 1) * (bottom - top) / (double) rows);
				int shift = k % 2 == 1 ? w / 4 : 0;
				g.setClip(0, y0, w, y1 - y0);
				// (round the texture's width: it repeats along the wall)
				g.drawImage(band, shift, y0, w, y1 - y0, null);
				if (shift != 0)
					g.drawImage(band, shift - w, y0, w, y1 - y0, null);
			}
		}
		finally
		{
			g.dispose();
		}
		return out;
	}
}
