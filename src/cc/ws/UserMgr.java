package cc.ws;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import javax.servlet.ServletConfig;
import javax.servlet.ServletOutputStream;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import cc.util.CsvReader;
import cc.util.Text;


public class UserMgr extends HttpServlet
{
	protected static final Object LOCK = new Object();
	static final int MIN_PASSWORD_LENGTH = 12;
	// SHA-256 of the public default password that earlier images shipped with.
	// It is compared by hash so the password itself does not appear in the source.
	static final String OLD_DEFAULT_PASSWORD_SHA256 = "cc038bbebd537f6adb617e4b91ba7dbc0caf668c02fecce3807771b38889e7da";
	protected static MessageDigest DIGEST;
	protected ArrayList<User> m_oCreds = new ArrayList();

	static
	{
		try
		{
			DIGEST = MessageDigest.getInstance("SHA-256");
		}
		catch (Exception oEx)
		{
		}
	}
	public UserMgr()
	{
	}


	@Override
	public void init()
	{
		ServletConfig oConf = getServletConfig();
		try (CsvReader oCsv = new CsvReader(new FileInputStream(oConf.getInitParameter("pwdfile"))))
		{
			while (oCsv.readLine() > 0)
				m_oCreds.add(new User(oCsv));
		}
		catch (Exception oEx)
		{
		}
		Collections.sort(m_oCreds, new User());
	}


	@Override
	public void doPost(HttpServletRequest oReq, HttpServletResponse oRep)
	{
		StringBuilder sBuf = new StringBuilder("{\n");
		String sPath = oReq.getPathInfo();
		if (sPath.contains("login"))
		{
			String sUname = oReq.getParameter("uname");
			String sPword = oReq.getParameter("pword");
			if (sUname != null && sUname.length() > 0 && sPword != null && sPword.length() > 0)
			{
				int nIndex = Collections.binarySearch(m_oCreds, sUname);
				if (nIndex >= 0)
				{
					User oUser = m_oCreds.get(nIndex);
					StringBuilder sSecPass = new StringBuilder();
					getSecurePassword(sPword, oUser.m_ySalt, sSecPass);
					if (Text.compare(oUser.m_sPass, sSecPass) == 0)
					{
						Session oSess = SessMgr.getSession(oReq, true);
						oSess.m_oUser = oUser; // save credentials in session
						sBuf.append("\t\"token\": \"").append(oSess.m_sToken).append("\"\n");
					}
				}
			}
		}
		else
		{
			Session oSess = SessMgr.getSession(oReq);
			if (sPath.contains("check"))
			{
				if (oSess != null)
					sBuf.append("\t\"token\": \"").append(oSess.m_sToken).append("\"\n");
			}
			else if (sPath.contains("logout"))
			{
					SessMgr.removeSession(oSess);
			}
			else if (sPath.contains("update"))
			{
			}
		}
		sBuf.append("}\n");
		
		oRep.setContentType("text/plain");
		try (ServletOutputStream oOut = oRep.getOutputStream())
		{
			for (int nIndex = 0; nIndex < sBuf.length(); nIndex++)
				oOut.print(sBuf.charAt(nIndex));
		}
		catch (Exception oEx)
		{
		}
	}


	static void getSecurePassword(String sPass, byte[] ySalt, StringBuilder sBuf)
	{
		synchronized(LOCK)
		{
			DIGEST.reset();
			DIGEST.update(ySalt);
			Text.toHexString(DIGEST.digest(sPass.getBytes()), sBuf);
		}
	}


	/**
	 * Checks a new password against the password rules, which apply to every
	 * user created with main: at least MIN_PASSWORD_LENGTH characters, not the
	 * same as the username (ignoring case), and not the old default password.
	 *
	 * @param sUser the username
	 * @param sPass the password, or null if none was given
	 * @return why the password is refused, or null if it is accepted
	 * @throws Exception if SHA-256 is not available
	 */
	static String checkPassword(String sUser, String sPass)
	   throws Exception
	{
		if (sPass == null || sPass.length() < MIN_PASSWORD_LENGTH)
			return "The password must be at least " + MIN_PASSWORD_LENGTH + " characters.";
		if (sPass.equalsIgnoreCase(sUser))
			return "The password must not be the same as the username.";
		byte[] yHash = MessageDigest.getInstance("SHA-256").digest(sPass.getBytes(StandardCharsets.UTF_8));
		if (Text.toHexString(yHash).equalsIgnoreCase(OLD_DEFAULT_PASSWORD_SHA256))
			return "The old default admin password is not allowed. Choose a new password.";
		return null;
	}


	public static void main(String[] sArgs)
	{
		if (sArgs.length < 1 || sArgs.length > 2)
		{
			System.err.println("Usage: UserMgr <username> [password]");
			System.err.println("If the password is omitted it is read from the first line of standard input.");
			System.exit(1);
		}
		String sUser = sArgs[0];

		byte[] ySalt = new byte[32]; // use 256-bit algorithm
		try
		{
			String sPass;
			if (sArgs.length == 2)
				sPass = sArgs[1];
			else // read from stdin so the password is not visible in the process list
				sPass = new java.io.BufferedReader(new java.io.InputStreamReader(System.in)).readLine();

			String sProblem = checkPassword(sUser, sPass);
			if (sProblem != null)
			{
				System.err.println("ERROR: " + sProblem);
				System.exit(1);
			}

			java.security.SecureRandom.getInstance("SHA1PRNG").nextBytes(ySalt);
			StringBuilder sBuf = new StringBuilder();
			UserMgr.getSecurePassword(sPass, ySalt, sBuf);

			System.out.print(sUser);
			System.out.print(",");
			System.out.print(Text.toHexString(ySalt));
			System.out.print(",");
			System.out.print(sBuf.toString());
			System.out.print(",");
			System.out.println("abcdefghijklmnopqrstWvwxyz");
			if (System.out.checkError()) // the user line could not be written
				throw new java.io.IOException("Failed to write the user entry");
		}
		catch (Exception oEx)
		{
			oEx.printStackTrace();
			System.exit(1); // a nonzero exit stops create_admin.sh from starting Tomcat
		}
	}
}
