package home.quiet.tv;

import android.content.Context;
import java.io.IOException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The catalog shows one folder choice. A saved shortcut carries the folder's stable ID. */
final class ShortcutFolder {
    static final String PICKER = "appFolder";

    static boolean bound(String id) {
        return AppFolderStore.validId(id);
    }

    static boolean alreadyAdded(List<String> ids, String candidate, String replacing) {
        if (!PICKER.equals(candidate) && !bound(candidate)) return ids.contains(candidate);
        for (String id : ids) {
            if (bound(id) && (!id.equals(replacing) || id.equals(candidate))) return true;
        }
        return false;
    }

    static boolean validSelection(List<String> ids, Collection<String> allowed, int limit) {
        if (ids == null || ids.size() > limit) return false;
        Set<String> distinct = new HashSet<>();
        for (String id : ids) {
            boolean folder = bound(id);
            if ((!folder && (PICKER.equals(id) || !allowed.contains(id)))
                    || !distinct.add(folder ? PICKER : id)) return false;
        }
        return true;
    }

    static String title(Context context, String id, boolean chinese) {
        if (bound(id)) {
            AppFolderStore.State state = state(context);
            AppFolderStore.Folder folder = state == null ? null : state.folders.get(id);
            if (folder != null) return folder.name;
        }
        return chinese ? "文件夹" : "Folder";
    }

    static boolean available(Context context, String id) {
        AppFolderStore.State state = state(context);
        return state != null && state.enabled && state.folders.containsKey(id);
    }

    static void checkBinding(Context context, List<String> before, List<String> after) throws IOException {
        for (String id : after) {
            if (bound(id) && !before.contains(id) && !available(context, id))
                throw new IOException("文件夹不可用，请重新选择");
        }
    }

    private static AppFolderStore.State state(Context context) {
        try {
            return new AppFolderStore(context).read();
        } catch (IllegalStateException error) {
            return null;
        }
    }
}
