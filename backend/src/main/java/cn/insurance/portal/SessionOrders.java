package cn.insurance.portal;

import jakarta.servlet.http.HttpSession;
import java.util.HashSet;
import java.util.Set;

/** Orders verified or created in the current session remain accessible across page navigation. */
public final class SessionOrders {
    private static final String KEY = "authorizedOrders";
    private SessionOrders() { }

    public static void grant(HttpSession session, String id) {
        synchronized (session) {
            Set<String> ids = new HashSet<>();
            Object current = session.getAttribute(KEY);
            if (current instanceof Set<?> values) for (Object value : values) if (value instanceof String s) ids.add(s);
            ids.add(id);
            session.setAttribute(KEY, ids);
            session.setAttribute("order", id);
        }
    }

    public static boolean owns(HttpSession session, String id) {
        synchronized (session) {
            Object current = session.getAttribute(KEY);
            return id.equals(session.getAttribute("order")) || current instanceof Set<?> values && values.contains(id);
        }
    }
}
