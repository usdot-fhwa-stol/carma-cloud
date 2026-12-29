/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package cc.ctrl;

import cc.util.XmlUtil;
import java.io.InputStream;
import java.util.ArrayList;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

/**
 * Parses a traffic control request (TCR) and checks its fields against the
 * ranges in cc_traffic_control_messages_asn1.txt. parseRequest throws a
 * SAXException that says what is wrong when a field is missing or out of
 * range.
 *
 * @author aaron.cherney
 */
public class TcmReqParser extends DefaultHandler2
{
	public static final int MAX_BOUNDS = 63; // bounds SEQUENCE (SIZE(1..63))
	static final int MIN_SCALE = -3; // scale INTEGER (-3..3)
	static final int MAX_SCALE = 3;
	static final int MIN_OFFSET = -32768; // deltax and deltay INTEGER (-32768..32767)
	static final int MAX_OFFSET = 32767;
	static final int MAX_LAT = 900000000; // 900000001 means unavailable
	static final int MIN_LON = -1799999999;
	static final int MAX_LON = 1800000000; // 1800000001 means unavailable
	static final long MAX_EPOCH_MINS = 153722867280912L;
	static final int MAX_REQID_DIGITS = 16; // Id64b, 8 bytes
	protected TcmReq m_oReq;
	protected StringBuilder m_sBuf = new StringBuilder();
	protected TcBounds m_oBounds;
	protected int[] m_nXs = new int[3];
	protected int[] m_nYs = new int[3];
	protected int m_nXCount = 0;
	protected int m_nYCount = 0;
	protected boolean m_bRefLat = false;
	protected boolean m_bRefLon = false;
	public int m_nPort = 10001;
	public boolean m_bList = false;
	public TcmReqParser()
	{
		super();
	}
	
	
	@Override
	public void characters(char[] cBuf, int nPos, int nLen)
	{
		m_sBuf.append(cBuf, nPos, nLen); // SAX can deliver the text of one element in several calls
	}
	
	
	@Override
 	public void startElement(String sUri, String sLocalName, 
		String sQname, Attributes iAtt)
	   throws SAXException
	{
		m_sBuf.setLength(0); // collect only the text of this element
		switch (sQname)
		{
			case "TrafficControlRequest":
			{
				readRequestAttributes(iAtt);
				break;
			}
			case "tcrV01":
			{
				m_oReq.m_sVersion = "1.0";
				break;
			}
			case "TrafficControlBounds":
			{
				startBounds();
				break;
			}
			case "bounds":
			{
				m_oReq.m_oBounds = new ArrayList();
				break;
			}

				
			default:

				
		}
	}
	
	
	@Override
 	public void endElement(String sUri, String sLocalName, String sQname)
	   throws SAXException
	{
		if (sQname.equals("TrafficControlBounds"))
			endBounds();
		else
			endValue(sQname);
	}


	@Override
	public void endDocument()
	   throws SAXException
	{
		if (m_oReq.m_sReqId == null)
			throw new SAXException("reqid is required");
		if (m_oReq.m_oBounds == null || m_oReq.m_oBounds.isEmpty())
			throw new SAXException("at least one bounds is required");
	}


	/**
	 * Reads the port and list attributes of the TrafficControlRequest element.
	 */
	protected void readRequestAttributes(Attributes iAtt)
	   throws SAXException
	{
		String sVal;
		if ((sVal = iAtt.getValue("port")) != null)
			m_nPort = (int)parseLong(sVal, "port", 1, 65535);
		m_bList = (sVal = iAtt.getValue("list")) != null ? Boolean.parseBoolean(sVal) : m_bList;
	}


	/**
	 * Starts a new bounds.
	 */
	protected void startBounds()
	{
		m_oBounds = new TcBounds();
		m_nXCount = 0;
		m_nYCount = 0;
		m_bRefLat = false;
		m_bRefLon = false;
	}


	/**
	 * Checks that the current bounds is complete and adds it to the request.
	 */
	protected void endBounds()
	   throws SAXException
	{
		if (m_oBounds == null)
			throw new SAXException("bounds ended before it started");
		if (!m_bRefLat || !m_bRefLon)
			throw new SAXException("bounds needs reflat and reflon");
		if (m_nXCount != 3 || m_nYCount != 3)
			throw new SAXException("bounds needs exactly 3 offsets, each with deltax and deltay");
		if (m_oReq.m_oBounds == null)
			m_oReq.m_oBounds = new ArrayList();
		if (m_oReq.m_oBounds.size() == MAX_BOUNDS)
			throw new SAXException("a request can have at most " + MAX_BOUNDS + " bounds");
		m_oBounds.setCorners(m_nXs, m_nYs, m_oReq.m_nScale);
		m_oReq.m_oBounds.add(m_oBounds);
		m_oBounds = null;
	}


	/**
	 * Stores the value of an element that holds a request or bounds field.
	 */
	protected void endValue(String sQname)
	   throws SAXException
	{
		switch (sQname)
		{
			case "reqid":
			{
				String sReqId = m_sBuf.toString().trim();
				if (!isHex(sReqId, MAX_REQID_DIGITS))
					throw new SAXException("reqid must be 1 to " + MAX_REQID_DIGITS + " hexadecimal digits");
				m_oReq.m_sReqId = sReqId;
				break;
			}
			
			case "reqseq":
			{
				m_oReq.m_nReqSeq = (int)parseLong(m_sBuf, "reqseq", 0, 255);
				break;
			}
			
			case "scale":
			{
				m_oReq.m_nScale = (int)parseLong(m_sBuf, "scale", MIN_SCALE, MAX_SCALE);
				break;
			}
			
			case "deltax":
			{
				if (m_oBounds == null || m_nXCount == 3)
					throw new SAXException("deltax must be one of the 3 offsets of a bounds");
				m_nXs[m_nXCount++] = (int)parseLong(m_sBuf, "deltax", MIN_OFFSET, MAX_OFFSET);
				break;
			}
			
			case "deltay":
			{
				if (m_oBounds == null || m_nYCount == 3)
					throw new SAXException("deltay must be one of the 3 offsets of a bounds");
				m_nYs[m_nYCount++] = (int)parseLong(m_sBuf, "deltay", MIN_OFFSET, MAX_OFFSET);
				break;
			}
			
			case "reflat":
			{
				if (m_oBounds == null)
					throw new SAXException("reflat must be inside a bounds");
				m_oBounds.m_nCorners[1] = (int)parseLong(m_sBuf, "reflat", -MAX_LAT, MAX_LAT);
				m_bRefLat = true;
				break;
			}
			
			case "reflon":
			{
				if (m_oBounds == null)
					throw new SAXException("reflon must be inside a bounds");
				m_oBounds.m_nCorners[0] = (int)parseLong(m_sBuf, "reflon", MIN_LON, MAX_LON);
				m_bRefLon = true;
				break;
			}
			
			case "oldest":
			{
				if (m_oBounds == null)
					throw new SAXException("oldest must be inside a bounds");
				m_oBounds.m_lOldest = parseLong(m_sBuf, "oldest", 0, MAX_EPOCH_MINS) * 60 * 1000; // convert epoch minutes to epoch milliseconds
				break;
			}
				
			default:
				break;
		}
	}
	
	
	public TcmReq parseRequest(InputStream oIn)
	   throws Exception
	{
		m_oReq = new TcmReq();
		XMLReader iXmlReader = XmlUtil.newXmlReader();
		iXmlReader.setContentHandler(this);
		iXmlReader.parse(new InputSource(oIn));
		
		return m_oReq;
	}


	/**
	 * Parses text as a whole number in a range.
	 *
	 * @throws SAXException if the text is not a number in the range
	 */
	protected static long parseLong(CharSequence sText, String sName, long lMin, long lMax)
	   throws SAXException
	{
		try
		{
			long lValue = Long.parseLong(sText.toString().trim());
			if (lValue >= lMin && lValue <= lMax)
				return lValue;
		}
		catch (NumberFormatException oEx)
		{
			// reported below
		}
		throw new SAXException(sName + " must be a whole number from " + lMin + " to " + lMax);
	}


	private static boolean isHex(String sText, int nMaxDigits)
	{
		if (sText.isEmpty() || sText.length() > nMaxDigits)
			return false;
		for (int nIndex = 0; nIndex < sText.length(); nIndex++)
		{
			char cDigit = sText.charAt(nIndex);
			if (!(cDigit >= '0' && cDigit <= '9' || cDigit >= 'a' && cDigit <= 'f' || cDigit >= 'A' && cDigit <= 'F'))
				return false;
		}
		return true;
	}
}
