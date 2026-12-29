package cc.rsu;

import cc.util.XmlUtil;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

import javax.xml.parsers.ParserConfigurationException;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

/**
 * Parses a BSM request and checks that it is complete:
 * a BSMRequest root element, an id with the BSM as hexadecimal text, and a
 * route with at least one point that has a latitude and a longitude.
 * v2xhubPort is optional.
 */
public class BSMRequestParser extends DefaultHandler2 {
	/**
	 * Valid latitudes and longitudes in 1/10th microdegrees. 900000001 and
	 * 1800000001 mean "unavailable" and are refused.
	 */
	static final long MAX_LATITUDE = 900000000L;
	static final long MIN_LONGITUDE = -1799999999L;
	static final long MAX_LONGITUDE = 1800000000L;
	protected BSMRequest bsmReq;
	protected Position loc = null;
	protected ArrayList<Position> route = null;
	protected StringBuilder m_sbuf = new StringBuilder();
	protected double TENTH_MICRO_DEG_PER_DEG = 10000000.0;
	private int depth = 0;
	private boolean inRoute = false;
	private boolean hasLatitude = false;
	private boolean hasLongitude = false;
	private String error = null;

	public BSMRequestParser() {
		super();
	}

	@Override
	public void characters(char[] cBuf, int nPos, int nLen) {
		m_sbuf.append(cBuf, nPos, nLen); // SAX can deliver the text of one element in several calls
	}

	@Override
	public void startElement(String sUri, String sLocalName, String sQname, Attributes iAtt) throws SAXException {
		m_sbuf.setLength(0); // collect only the text of this element
		String name = sQname.toLowerCase();
		if (depth++ == 0 && !name.equals("bsmrequest")) {
			throw new SAXException("the root element must be BSMRequest");
		}
		switch (name) {
		case "route":
			if (route != null) {
				throw new SAXException("BSMRequest has more than one route");
			}
			route = new ArrayList<>();
			inRoute = true;
			break;
		case "point":
			if (!inRoute || loc != null) {
				throw new SAXException("point must be inside route");
			}
			loc = new Position();
			hasLatitude = false;
			hasLongitude = false;
			break;
		case "latitude":
		case "longitude":
			if (loc == null) {
				throw new SAXException(sQname + " must be inside point");
			}
			break;
		default:
			break;
		}
	}

	@Override
	public void endElement(String sUri, String sLocalName, String sQname) throws SAXException {
		--depth;
		switch (sQname.toLowerCase()) {
		case "id":
			if (bsmReq.getId() != null) {
				throw new SAXException("BSMRequest has more than one id");
			}
			String id = m_sbuf.toString().trim();
			if (!isHex(id)) {
				throw new SAXException("id must be the BSM as hexadecimal text");
			}
			bsmReq.setId(id);
			break;
		case "route":
			inRoute = false;
			bsmReq.setRoute(route);
			break;
		case "v2xhubport":
			bsmReq.v2xhub_port = V2xHubPorts.parsePort(m_sbuf.toString());
			if (bsmReq.v2xhub_port < 0) {
				throw new SAXException("v2xhubPort must be a number from 1 to 65535");
			}
			break;
		case "point":
			if (!hasLatitude || !hasLongitude) {
				throw new SAXException("every point needs one latitude and one longitude");
			}
			route.add(loc);
			loc = null;
			break;
		case "latitude":
			if (hasLatitude) {
				throw new SAXException("point has more than one latitude");
			}
				/***
				 * /ASN.1 Representation:
				 * Latitude ::= INTEGER (-900000000..900000001)
				 * Longitude ::= INTEGER (-1799999999..1800000001)
				 * The incoming latitude and longitude values need to be devided (in 1/10th micodegree) by 10000000.0 before passing it on to the rest of the system
				 */
			loc.setLatitude(parseLong(m_sbuf, "latitude", -MAX_LATITUDE, MAX_LATITUDE) / TENTH_MICRO_DEG_PER_DEG);
			hasLatitude = true;
			break;
		case "longitude":
			if (hasLongitude) {
				throw new SAXException("point has more than one longitude");
			}
			loc.setlongitude(parseLong(m_sbuf, "longitude", MIN_LONGITUDE, MAX_LONGITUDE) / TENTH_MICRO_DEG_PER_DEG);
			hasLongitude = true;
			break;
		default:
			break;
		}
	}

	@Override
	public void endDocument() throws SAXException {
		if (bsmReq.getId() == null) {
			throw new SAXException("id is required");
		}
		if (route == null || route.isEmpty()) {
			throw new SAXException("route with at least one point is required");
		}
	}

	/**
	 * @return the BSM request, or null if the XML is malformed or incomplete.
	 *         getError then says why.
	 */
	public BSMRequest parseRequest(InputStream oIn) {
		bsmReq = new BSMRequest();
		loc = null;
		route = null;
		depth = 0;
		inRoute = false;
		error = null;
		try {
			XMLReader iXmlReader = XmlUtil.newXmlReader();
			iXmlReader.setContentHandler(this);
			iXmlReader.parse(new InputSource(oIn));
			return bsmReq;
		} catch (SAXException | ParserConfigurationException | IOException e) {
			error = e.getMessage();
		}
		return null;
	}

	/**
	 * @return why the last parseRequest returned null, or null if it did not
	 */
	public String getError() {
		return error;
	}

	/**
	 * Parses the text of an element as a whole number in a range.
	 *
	 * @throws SAXException if the text is not a number in the range
	 */
	static long parseLong(CharSequence text, String name, long min, long max) throws SAXException {
		try {
			long value = Long.parseLong(text.toString().trim());
			if (value >= min && value <= max) {
				return value;
			}
		} catch (NumberFormatException e) {
			// reported below
		}
		throw new SAXException(name + " must be a whole number from " + min + " to " + max);
	}

	private static boolean isHex(String text) {
		if (text.isEmpty()) {
			return false;
		}
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) {
				return false;
			}
		}
		return true;
	}
}
