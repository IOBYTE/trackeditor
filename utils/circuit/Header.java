package utils.circuit;

public class Header {
	private String	name		= null;
	private String	shortName	= null;
	private String	category	= "road";
	private String	subcategory	= null;
	private String	carCategory	= null;
	private int		version		= 4;
	private String	author		= null;
	private String	email		= null;
	private String	copyright	= null;
	private String	description	= null;
	private String	disabledPenalties	= null;	// Speed Dreams only: ';' separated list
	/**
	 * CSR, experimental: the precision its track loader builds the track in, "float"
	 * or "double" (null: not set, float). Set on a new track with the experimental
	 * preference on; kept whenever a track has it. In double the rounding doesn't add up around the lap,
	 * so the track ends where it starts, as the editor works it out.
	 */
	private String	loaderPrecision	= null;
	/**
	 * CSR, experimental: how its trackgen measures a barrier wall's width, "road"
	 * (square to the road, as the games always have; null: not set, road) or "edge"
	 * (square to the side's edge the wall stands on, its joins mitred and its ends
	 * square, so a wall on a tapering side is as thick as its width). Set on a new
	 * track with the experimental preference on; kept whenever a track has it.
	 */
	private String	wallWidth		= null;

	/**
	 * @return Returns the name.
	 */
	public String getName()
	{
		return name;
	}
	/**
	 * @param name
	 *            The name to set.
	 */
	public void setName(String name)
	{
		this.name = name;
	}

	public String getShortName()
	{
		return shortName;
	}
	public void setShortName(String shortName)
	{
		this.shortName = shortName;
	}

	/**
	 * @return Returns the category.
	 */
	public String getCategory()
	{
		return category;
	}
	/**
	 * @param category
	 *            The category to set.
	 */
	public void setCategory(String category)
	{
		this.category = category;
	}

	/**
	 * @return Returns the subcategory.
	 */
	public String getSubcategory()
	{
		return subcategory;
	}
	/**
	 * @param subcategory
	 *            The subcategory to set.
	 */
	public void setSubcategory(String subcategory)
	{
		this.subcategory = subcategory;
	}

	public String getCarCategory()
	{
		return carCategory;
	}
	public void setCarCategory(String carCategory)
	{
		this.carCategory = carCategory;
	}

	/**
	 * @return Returns the version.
	 */
	public int getVersion()
	{
		return version;
	}
	/**
	 * @param version
	 *            The version to set.
	 */
	public void setVersion(int version)
	{
		this.version = version;
	}

	/**
	 * @return Returns the author.
	 */
	public String getAuthor()
	{
		return author;
	}
	/**
	 * @param author
	 *            The author to set.
	 */
	public void setAuthor(String author)
	{
		this.author = author;
	}

	/**
	 * @return Returns the description.
	 */
	public String getDescription()
	{
		return description;
	}
	/**
	 * @param author
	 *            The description to set.
	 */
	public void setDescription(String description)
	{
		this.description = description;
	}

	public String getCopyright()
	{
		return copyright;
	}

	public void setCopyright(String copyright)
	{
		this.copyright = copyright;
	}

	public String getEmail()
	{
		return email;
	}

	public void setEmail(String email)
	{
		this.email = email;
	}

	public String getDisabledPenalties()
	{
		return disabledPenalties;
	}

	public void setDisabledPenalties(String disabledPenalties)
	{
		this.disabledPenalties = disabledPenalties;
	}

	/** @return CSR: "float" or "double", the precision the game builds the track in; null if not set (float) */
	public String getLoaderPrecision()
	{
		return loaderPrecision;
	}

	public void setLoaderPrecision(String loaderPrecision)
	{
		this.loaderPrecision = loaderPrecision;
	}

	/** the value of "loader precision" that builds the track in doubles (CSR) */
	public static final String	LOADER_PRECISION_DOUBLE	= "double";

	/** @return CSR: "road" or "edge", how trackgen measures a barrier wall's width; null if not set (road) */
	public String getWallWidth()
	{
		return wallWidth;
	}

	public void setWallWidth(String wallWidth)
	{
		this.wallWidth = wallWidth;
	}

	/** the values of "wall width": square to the road (the games', and an unset one's) and square to the side's edge (CSR) */
	public static final String	WALL_WIDTH_ROAD	= "road";
	public static final String	WALL_WIDTH_EDGE	= "edge";

	/**
	 * @return true if penalty (e.g. "slowdown") is in the disabled penalties list.
	 */
	public boolean hasDisabledPenalty(String penalty)
	{
		if (disabledPenalties == null)
			return false;

		for (String token : disabledPenalties.split(";"))
		{
			if (token.equals(penalty))
				return true;
		}

		return false;
	}

	/**
	 * Adds or removes one penalty, keeping any other entries in the list.
	 */
	public void setDisabledPenalty(String penalty, boolean disabled)
	{
		if (hasDisabledPenalty(penalty) == disabled)
			return;

		java.util.List<String> tokens = new java.util.ArrayList<String>();

		if (disabledPenalties != null)
		{
			for (String token : disabledPenalties.split(";"))
			{
				if (!token.isEmpty() && !token.equals(penalty))
					tokens.add(token);
			}
		}

		if (disabled)
			tokens.add(penalty);

		disabledPenalties = tokens.isEmpty() ? null : String.join(";", tokens);
	}

	public void dump(String indent)
    {
		System.out.println(indent + "Header");
		System.out.println(indent + "  name        : " + name);
		System.out.println(indent + "  shortName   : " + shortName);
		System.out.println(indent + "  category    : " + category);
		System.out.println(indent + "  subcategory : " + subcategory);
		System.out.println(indent + "  carCategory : " + carCategory);
		System.out.println(indent + "  version     : " + version);
		System.out.println(indent + "  author      : " + author);
		System.out.println(indent + "  email       : " + email);
		System.out.println(indent + "  copyright   : " + copyright);
		System.out.println(indent + "  description : " + description);
		System.out.println(indent + "  disabledPenalties : " + disabledPenalties);
    }
}
