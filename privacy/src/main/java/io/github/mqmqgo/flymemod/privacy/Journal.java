package io.github.mqmqgo.flymemod.privacy;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/** Private, device-local write-ahead recovery log. Do not sync between devices or users. */
final class Journal implements Protection.Store {
    private final AtomicFile file;

    Journal(File privateDirectory) {
        file = new AtomicFile(new File(privateDirectory, "privacy-v1.properties"));
    }

    @Override public Map<Rule, Change> read() throws IOException {
        Map<Rule, Change> saved = new LinkedHashMap<>();
        if (!file.getBaseFile().exists()) return saved;
        Properties data = new Properties();
        try (FileInputStream in = file.openRead()) {
            data.load(in);
            for (Rule rule : Rule.ALL) {
                String record = data.getProperty(rule.id());
                if (record == null) continue;
                String[] fields = record.split("\\n", 2);
                if (fields.length != 2) throw new IOException("恢复记录不完整，已暂停写入");
                saved.put(rule, new Change(rule, fields[1], fields[0]));
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("恢复记录异常，已暂停写入", invalid);
        }
        if (saved.size() != data.size()) throw new IOException("存在不兼容的恢复记录，请检查应用版本");
        return saved;
    }

    @Override public void write(Map<Rule, Change> saved) throws IOException {
        Properties data = new Properties();
        for (Change change : saved.values()) {
            data.setProperty(change.rule().id(), change.target() + "\n" + change.original());
        }
        FileOutputStream out = file.startWrite();
        try {
            data.store(out, null);
            out.getFD().sync();
            file.finishWrite(out);
        } catch (IOException failure) {
            file.failWrite(out);
            throw failure;
        }
        // AtomicFile.finishWrite can log some filesystem failures without throwing.
        if (!saved.equals(read())) throw new IOException("无法保存恢复记录，已暂停写入");
    }
}
