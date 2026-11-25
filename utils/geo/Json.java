package utils.geo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small JSON reader for the web services' answers (Java 8 has none): objects
 * become Maps, arrays Lists, numbers Doubles, and true, false and null Boolean and
 * null.
 */
public final class Json
{
	private final String	text;
	private int				at;

	private Json(String text)
	{
		this.text = text;
	}

	public static Object parse(String text) throws IOException
	{
		Json json = new Json(text);
		json.space();
		Object value = json.value();
		json.space();
		if (json.at < text.length())
			throw json.error("extra text");
		return value;
	}

	/** @return the object's member as a Map, or null */
	@SuppressWarnings("unchecked")
	public static Map<String, Object> object(Object o, String name)
	{
		Object v = o instanceof Map ? ((Map<String, Object>) o).get(name) : null;
		return v instanceof Map ? (Map<String, Object>) v : null;
	}

	/** @return the object's member as a List, or an empty one */
	@SuppressWarnings("unchecked")
	public static List<Object> array(Object o, String name)
	{
		Object v = o instanceof Map ? ((Map<String, Object>) o).get(name) : null;
		return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
	}

	/** @return the object's member as a String, or null */
	@SuppressWarnings("unchecked")
	public static String string(Object o, String name)
	{
		Object v = o instanceof Map ? ((Map<String, Object>) o).get(name) : null;
		return v == null ? null : v.toString();
	}

	/** @return the object's member as a number (a number or a numeric string), or NaN */
	@SuppressWarnings("unchecked")
	public static double number(Object o, String name)
	{
		Object v = o instanceof Map ? ((Map<String, Object>) o).get(name) : null;
		if (v instanceof Double)
			return (Double) v;
		if (v instanceof String)
		{
			try
			{
				return Double.parseDouble((String) v);
			}
			catch (NumberFormatException e)
			{
				return Double.NaN;
			}
		}
		return Double.NaN;
	}

	private Object value() throws IOException
	{
		if (at >= text.length())
			throw error("unexpected end");
		char c = text.charAt(at);
		switch (c)
		{
			case '{':
				return object();
			case '[':
				return array();
			case '"':
				return string();
			case 't':
				return word("true", Boolean.TRUE);
			case 'f':
				return word("false", Boolean.FALSE);
			case 'n':
				return word("null", null);
			default:
				return number();
		}
	}

	private Map<String, Object> object() throws IOException
	{
		Map<String, Object> map = new LinkedHashMap<String, Object>();
		at++;
		space();
		if (peek() == '}')
		{
			at++;
			return map;
		}
		while (true)
		{
			space();
			if (peek() != '"')
				throw error("a name expected");
			String name = string();
			space();
			if (peek() != ':')
				throw error("':' expected");
			at++;
			space();
			map.put(name, value());
			space();
			char c = peek();
			at++;
			if (c == '}')
				return map;
			if (c != ',')
				throw error("',' or '}' expected");
		}
	}

	private List<Object> array() throws IOException
	{
		List<Object> list = new ArrayList<Object>();
		at++;
		space();
		if (peek() == ']')
		{
			at++;
			return list;
		}
		while (true)
		{
			space();
			list.add(value());
			space();
			char c = peek();
			at++;
			if (c == ']')
				return list;
			if (c != ',')
				throw error("',' or ']' expected");
		}
	}

	private String string() throws IOException
	{
		StringBuilder s = new StringBuilder();
		at++;
		while (true)
		{
			if (at >= text.length())
				throw error("unterminated string");
			char c = text.charAt(at++);
			if (c == '"')
				return s.toString();
			if (c != '\\')
			{
				s.append(c);
				continue;
			}
			if (at >= text.length())
				throw error("unterminated string");
			char e = text.charAt(at++);
			switch (e)
			{
				case 'n':
					s.append('\n');
					break;
				case 't':
					s.append('\t');
					break;
				case 'r':
					s.append('\r');
					break;
				case 'b':
					s.append('\b');
					break;
				case 'f':
					s.append('\f');
					break;
				case 'u':
					if (at + 4 > text.length())
						throw error("bad escape");
					s.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
					at += 4;
					break;
				default:
					s.append(e);
			}
		}
	}

	private Double number() throws IOException
	{
		int start = at;
		while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0)
			at++;
		if (start == at)
			throw error("unexpected '" + text.charAt(at) + "'");
		try
		{
			return Double.valueOf(text.substring(start, at));
		}
		catch (NumberFormatException e)
		{
			throw error("bad number");
		}
	}

	private Object word(String word, Object value) throws IOException
	{
		if (!text.startsWith(word, at))
			throw error("unexpected text");
		at += word.length();
		return value;
	}

	private char peek() throws IOException
	{
		if (at >= text.length())
			throw error("unexpected end");
		return text.charAt(at);
	}

	private void space()
	{
		while (at < text.length() && Character.isWhitespace(text.charAt(at)))
			at++;
	}

	private IOException error(String what)
	{
		return new IOException("JSON: " + what + " at character " + at);
	}
}
