package cc.rsu;

import cc.util.XmlUtil;
import java.io.IOException;
import java.io.InputStream;

import javax.xml.parsers.ParserConfigurationException;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

/**
 * Parse RSU location request in XML format and populate RSULocation object.
 * The request must have an RSULocationRequest root element with exactly one
 * id, latitude, longitude and v2xhubPort.
 */
public class RSULocationParser extends DefaultHandler2 {
	static final int MAX_ID_LENGTH = 255;
	protected RSULocation rsu_loc;
	protected StringBuilder m_sbuf = new StringBuilder();
	protected double HUNDREDTH_MICRO_DEG_PER_DEG = 100000000.0;
	private int depth = 0;
	private boolean hasLatitude = false;
	private boolean hasLongitude = false;
	private String error = null;

	public RSULocationParser() {
		super();
	}

	@Override
	public void characters(char[] cBuf, int nPos, int nLen) {
		m_sbuf.append(cBuf, nPos, nLen); // SAX can deliver the text of one element in several calls
	}

	@Override
	public void startElement(String sUri, String sLocalName, String sQname, Attributes iAtt) throws SAXException {
		m_sbuf.setLength(0); // collect only the text of this element
		if (depth++ == 0 && !sQname.equalsIgnoreCase("rsulocationrequest")) {
			throw new SAXException("the root element must be RSULocationRequest");
		}
	}

	@Override
	public void endElement(String sUri, String sLocalName, String sQname) throws SAXException {
		--depth;
		switch (sQname.toLowerCase()) {
			case "rsulocationrequest":
				break;
			case "id":
				if (rsu_loc.id != null) {
					throw new SAXException("RSULocationRequest has more than one id");
				}
				String id = m_sbuf.toString().trim();
				if (id.isEmpty() || id.length() > MAX_ID_LENGTH) {
					throw new SAXException("id must have 1 to " + MAX_ID_LENGTH + " characters");
				}
				rsu_loc.id = id;
				break;
			case "latitude":
				if (hasLatitude) {
					throw new SAXException("RSULocationRequest has more than one latitude");
				}
				long maxLatitude = (long) (90 * HUNDREDTH_MICRO_DEG_PER_DEG);
				rsu_loc.latitude = (BSMRequestParser.parseLong(m_sbuf, "latitude", -maxLatitude, maxLatitude) / HUNDREDTH_MICRO_DEG_PER_DEG);
				hasLatitude = true;
				break;
			case "longitude":
				if (hasLongitude) {
					throw new SAXException("RSULocationRequest has more than one longitude");
				}
				long maxLongitude = (long) (180 * HUNDREDTH_MICRO_DEG_PER_DEG);
				rsu_loc.longitude = (BSMRequestParser.parseLong(m_sbuf, "longitude", -maxLongitude, maxLongitude) / HUNDREDTH_MICRO_DEG_PER_DEG);
				hasLongitude = true;
				break;
			case "v2xhubport":
				if (rsu_loc.v2xhub_port != 0) {
					throw new SAXException("RSULocationRequest has more than one v2xhubPort");
				}
				rsu_loc.v2xhub_port = V2xHubPorts.parsePort(m_sbuf.toString());
				if (rsu_loc.v2xhub_port < 0) {
					throw new SAXException("v2xhubPort must be a number from 1 to 65535");
				}
				break;
			default:
				break;
		}
	}

	@Override
	public void endDocument() throws SAXException {
		if (rsu_loc.id == null) {
			throw new SAXException("id is required");
		}
		if (!hasLatitude || !hasLongitude) {
			throw new SAXException("latitude and longitude are required");
		}
		if (rsu_loc.v2xhub_port == 0) {
			throw new SAXException("v2xhubPort is required");
		}
	}

	/**
	 * @return the RSU location, or null if the XML is malformed or incomplete.
	 *         getError then says why.
	 */
	public RSULocation parseRequest(InputStream oIn) {
		rsu_loc = new RSULocation();
		depth = 0;
		hasLatitude = false;
		hasLongitude = false;
		error = null;
		try {
			XMLReader iXmlReader = XmlUtil.newXmlReader();
			iXmlReader.setContentHandler(this);
			iXmlReader.parse(new InputSource(oIn));
			return rsu_loc;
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

}
