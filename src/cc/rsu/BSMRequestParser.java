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

public class BSMRequestParser extends DefaultHandler2 {
	protected BSMRequest bsmReq;
	protected Position loc = null;
	protected ArrayList<Position> route = null;
	protected StringBuilder m_sbuf = new StringBuilder();
	protected double TENTH_MICRO_DEG_PER_DEG = 10000000.0;

	public BSMRequestParser() {
		super();
	}

	@Override
	public void characters(char[] cBuf, int nPos, int nLen) {
		m_sbuf.append(cBuf, nPos, nLen); // SAX can deliver the text of one element in several calls
	}

	@Override
	public void startElement(String sUri, String sLocalName, String sQname, Attributes iAtt) {
		m_sbuf.setLength(0); // collect only the text of this element
		switch (sQname.toLowerCase()) {
		case "bsmrequest":
			break;
		case "v2xhubport":
			break;
		case "id":
			break;
		case "route":
			if (route == null) {
				route = new ArrayList<>();
			}
			break;
		case "point":
			loc = new Position();
			break;
		default:
			break;
		}
	}

	@Override
	public void endElement(String sUri, String sLocalName, String sQname) throws SAXException {
		switch (sQname.toLowerCase()) {
		case "bsmrequest":
			break;
		case "id":
			bsmReq.setId(m_sbuf.toString());
			break;
		case "route":
			bsmReq.setRoute(route);
			break;
		case "v2xhubport":
			bsmReq.v2xhub_port = V2xHubPorts.parsePort(m_sbuf.toString());
			if (bsmReq.v2xhub_port < 0) {
				throw new SAXException("v2xhubPort must be a number from 1 to 65535");
			}
			break;
		case "point":
			route.add(loc);
			break;
		case "latitude":
				/***
				 * /ASN.1 Representation:
				 * Latitude ::= INTEGER (-900000000..900000001)
				 * Longitude ::= INTEGER (-1799999999..1800000001)
				 * The incoming latitude and longitude values need to be devided (in 1/10th micodegree) by 10000000.0 before passing it on to the rest of the system
				 */
			loc.setLatitude((Long.parseLong(m_sbuf.toString()) / TENTH_MICRO_DEG_PER_DEG));
			break;
		case "longitude":
			loc.setlongitude((Long.parseLong(m_sbuf.toString()) / TENTH_MICRO_DEG_PER_DEG));
			break;
		default:
			break;
		}
	}

	public BSMRequest parseRequest(InputStream oIn) {
		try {
			bsmReq = new BSMRequest();
			XMLReader iXmlReader = XmlUtil.newXmlReader();
			iXmlReader.setContentHandler(this);
			iXmlReader.parse(new InputSource(oIn));
			return bsmReq;
		} catch (SAXException e) {
			e.printStackTrace();
		} catch (ParserConfigurationException e) {
			e.printStackTrace();
		} catch (IOException e) {
			e.printStackTrace();
		} catch (NumberFormatException e) { // latitude or longitude is not a number
			e.printStackTrace();
		}
		return null;
	}

}