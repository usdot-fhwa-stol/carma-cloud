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

/**
 * Parses version 0.1 traffic control requests, where the bounds element holds
 * the fields of one bounds. Uses the same field checks as TcmReqParser.
 *
 * @author aaron.cherney
 */
public class TcmReqParser2 extends TcmReqParser
{
	public TcmReqParser2()
	{
		super();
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

			case "bounds":
			{
				startBounds();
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
		if (sQname.equals("bounds"))
			endBounds();
		else
			endValue(sQname);
	}

	
	@Override
	public TcmReq parseRequest(InputStream oIn)
	   throws Exception
	{
		m_oReq = new TcmReq();
		m_oReq.m_sVersion = "0.1";
		XMLReader iXmlReader = XmlUtil.newXmlReader();
		iXmlReader.setContentHandler(this);
		iXmlReader.parse(new InputSource(oIn));
		
		return m_oReq;
	}
}
