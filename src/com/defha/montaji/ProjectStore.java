package com.defha.montaji;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Projects as JSON files in app-private storage. */
public final class ProjectStore {
    private final File dir;

    public ProjectStore(Context context) {
        dir = new File(context.getFilesDir(), "projects");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    public void save(Project project) {
        try {
            project.modifiedMs = System.currentTimeMillis();
            File f = new File(dir, project.id + ".json");
            File tmp = new File(dir, project.id + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(project.toJson()
                    .getBytes(StandardCharsets.UTF_8));
            out.close();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(f);
        } catch (Exception ignored) {
        }
    }

    public List<Project> list() {
        List<Project> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.getName().endsWith(".json")) continue;
                try {
                    StringBuilder sb = new StringBuilder();
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(
                                    new FileInputStream(f),
                                    StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    reader.close();
                    out.add(Project.fromJson(sb.toString()));
                } catch (Exception ignored) {
                }
            }
        }
        Collections.sort(out, new Comparator<Project>() {
            @Override public int compare(Project a, Project b) {
                return Long.compare(b.modifiedMs, a.modifiedMs);
            }
        });
        return out;
    }

    public void delete(Project project) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir, project.id + ".json").delete();
    }
}
