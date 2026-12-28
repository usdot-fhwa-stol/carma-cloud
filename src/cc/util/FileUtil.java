/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package cc.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Set;

/**
 *
 * @author aaron.cherney
 */
public abstract class FileUtil
{
	public static FileAttribute[] DIRPERS = new FileAttribute[]{PosixFilePermissions.asFileAttribute(EnumSet.of(PosixFilePermission.OWNER_READ,
		PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.OWNER_WRITE, 
		PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.GROUP_READ, 
		PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_EXECUTE))};
	public static FileAttribute[] FILEPERS = new FileAttribute[]{PosixFilePermissions.asFileAttribute(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, 
		PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ))};

	public static Set<StandardOpenOption> APPENDTO = EnumSet.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	public static Set<StandardOpenOption> WRITE = EnumSet.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
	public static Set<StandardOpenOption> READ = EnumSet.of(StandardOpenOption.READ);
	
	
	public static OutputStream newOutputStream(Path oPath)
	   throws IOException
	{
		return newOutputStream(oPath, WRITE, FILEPERS);
	}
	
	
	public static OutputStream newOutputStream(Path oPath, Set<StandardOpenOption>oOpts, FileAttribute<?>... oAttrs)
	   throws IOException
	{
		return Channels.newOutputStream(Files.newByteChannel(oPath, oOpts, oAttrs));
	}
	
	
	public static InputStream newInputStream(Path oPath)
	   throws IOException
	{
		return Channels.newInputStream(Files.newByteChannel(oPath, READ));
	}


	/**
	 * Resolves a path received in a request against a base directory and
	 * makes sure the result stays inside that directory. Relative paths are
	 * resolved against the base directory; absolute paths are used as given.
	 * The result is normalized, so ".." segments cannot leave the base directory.
	 * Symbolic links are followed, so a link inside the base directory that
	 * points outside it is rejected, and so is a link whose target is missing.
	 * A file that does not exist is accepted, so callers can still answer 404.
	 *
	 * @param sBaseDir directory the path must stay inside
	 * @param sUserPath path received in the request
	 * @return the real path, with links resolved, or null if it is missing,
	 * invalid, or outside the base directory
	 */
	public static Path resolveUnder(String sBaseDir, String sUserPath)
	{
		if (sBaseDir == null || sUserPath == null || sUserPath.isEmpty())
			return null;
		try
		{
			Path oBase = Paths.get(sBaseDir).toAbsolutePath().normalize();
			Path oPath = oBase.resolve(sUserPath).normalize();
			if (!oPath.startsWith(oBase) || oPath.equals(oBase))
				return null;
			// normalize() does not follow symbolic links, so check where the path really leads
			Path oRealBase = toRealPath(oBase);
			Path oRealPath = toRealPath(oPath);
			if (!oRealPath.startsWith(oRealBase) || oRealPath.equals(oRealBase))
				return null;
			return oRealPath;
		}
		catch (InvalidPathException | IOException oEx) // for example a NUL character, or a link to a missing file
		{
			return null;
		}
	}
	
	
	/**
	 * Follows the symbolic links of the longest part of the path that exists,
	 * and appends the rest of the path, which does not exist yet.
	 *
	 * @param oPath absolute, normalized path
	 * @return the real path
	 * @throws IOException if a link points to a file that does not exist
	 */
	private static Path toRealPath(Path oPath)
	   throws IOException
	{
		Path oExisting = oPath;
		while (oExisting != null && !Files.exists(oExisting, LinkOption.NOFOLLOW_LINKS))
			oExisting = oExisting.getParent();
		if (oExisting == null)
			return oPath;
		return oExisting.toRealPath().resolve(oExisting.relativize(oPath));
	}
}
