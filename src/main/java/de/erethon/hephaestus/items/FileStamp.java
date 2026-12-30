package de.erethon.hephaestus.items;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;

/**
 * What tells without opening a file whether it is still the same. One lookup, which matters on slow disks.
 *
 * @param identity on Linux also changes if a file is replaced, renamed or written with its old time and size
 * @param settled  whether the last change was long enough ago. Right after one, another could leave the same times
 */
record FileStamp(boolean directory, long size, FileTime modified, Object identity, boolean settled) {

    private static final long SETTLED_MILLIS = 2_000;
    private static final boolean UNIX = FileSystems.getDefault().supportedFileAttributeViews().contains("unix");

    /** @return null if the file is gone or cannot be accessed */
    static FileStamp of(File file, long now) {
        try {
            if (UNIX) {
                Map<String, Object> attributes = Files.readAttributes(file.toPath(), "unix:isDirectory,size,lastModifiedTime,ctime,ino");
                FileTime modified = (FileTime) attributes.get("lastModifiedTime");
                FileTime changed = (FileTime) attributes.get("ctime");
                return new FileStamp((Boolean) attributes.get("isDirectory"), (Long) attributes.get("size"), modified,
                        List.of(attributes.get("ino"), changed), settled(modified, now) && settled(changed, now));
            }
            BasicFileAttributes attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
            return new FileStamp(attributes.isDirectory(), attributes.size(), attributes.lastModifiedTime(), attributes.creationTime(),
                    settled(attributes.lastModifiedTime(), now));
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean settled(FileTime time, long now) {
        return time.toMillis() < now - SETTLED_MILLIS;
    }

    /** @param earlier taken before the file was read */
    boolean provesUnchangedSince(FileStamp earlier) {
        return earlier != null && earlier.settled && size == earlier.size && modified.equals(earlier.modified) && identity.equals(earlier.identity);
    }
}
