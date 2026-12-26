package webui;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;

import org.json.JSONObject;

/**
 * Keeps the portals' data in one JSON file on this computer, so it is still there after a restart.
 * The file holds the secret keys of the demo organisations and wallets in plain text: it stays in the
 * folder {@code ppssi-data}, which Git ignores, and must not be shared.
 */
public final class DataStore {

    static final int VERSION = 1;

    private final Path file;
    private FileChannel lock;
    private String notice = "";
    private Instant savedAt;

    public DataStore(Path folder, String name) {
        this.file = folder.resolve(name).toAbsolutePath();
        try {
            Files.createDirectories(folder);
            lock = FileChannel.open(file.resolveSibling(name + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (lock.tryLock() == null) {
                notUsable("another copy of the server is already using " + folder);
            }
        } catch (OverlappingFileLockException e) {
            notUsable("another copy of the server is already using " + folder);
        } catch (IOException e) {
            notUsable(e.toString());
        }
    }

    private void notUsable(String why) {
        close();
        notice = "Data is not being saved: " + why + ".";
    }

    /** The saved data, or null when there is none. A file that cannot be read is kept aside, never overwritten. */
    public JSONObject load() {
        if (lock == null || !Files.exists(file)) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(Files.readString(file));
            if (o.getInt("version") != VERSION) {
                throw new IllegalStateException("saved by another version of the project");
            }
            savedAt = Files.getLastModifiedTime(file).toInstant();
            return o;
        } catch (IOException | RuntimeException e) {
            setAside("The saved data could not be read (" + e.getMessage() + ")");
            return null;
        }
    }

    /** Renames the data file, so that a new one can start without losing it. */
    public void setAside(String why) {
        Path kept = file.resolveSibling(file.getFileName() + ".old-" + System.currentTimeMillis());
        try {
            Files.move(file, kept);
            notice = why + ". A new network was started and the old file is kept as " + kept.getFileName() + ".";
        } catch (IOException e) {
            notUsable("the old file could not be set aside: " + e.getMessage());
        }
    }

    public void save(JSONObject data) {
        if (lock == null) {
            return;
        }
        // [Technology] Local data file: written to a second file first, so a power cut never leaves half a file
        Path next = file.resolveSibling(file.getFileName() + ".new");
        try {
            Files.writeString(next, data.put("version", VERSION).toString());
            if (Files.getFileStore(next).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(next, PosixFilePermissions.fromString("rw-------"));
            }
            replace(next);
            savedAt = Instant.now();
            if (notice.startsWith("Data is not")) {
                notice = "";
            }
        } catch (IOException e) {
            notice = "Data is not being saved: " + e + ".";
        }
    }

    private void replace(Path next) throws IOException {
        for (int attempt = 1;; attempt++) {
            try {
                Files.move(next, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (FileSystemException e) { // on Windows a virus scanner can hold the file for a moment
                if (attempt == 5) {
                    throw e;
                }
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException i) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    public void delete() {
        try {
            if (lock != null) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            throw new IllegalStateException("The saved data could not be deleted: " + e.getMessage());
        }
    }

    /** What the pages show: is the data saved, where, and when. */
    public JSONObject status() {
        return new JSONObject().put("saved", lock != null && savedAt != null && !notice.startsWith("Data is not"))
                .put("file", file.toString()).put("at", savedAt == null ? "" : savedAt.toString()).put("notice", notice);
    }

    /** Lets another server use the file. */
    public void close() {
        try {
            if (lock != null) {
                lock.close();
            }
        } catch (IOException e) {
            // the lock ends with the program
        }
        lock = null;
    }
}
