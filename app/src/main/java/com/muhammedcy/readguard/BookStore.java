package com.muhammedcy.readguard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Saves books and the pages read each day on the phone. */
public class BookStore {

    public static class Book {
        public String name = "";
        public int total;
        public int startRead;                         // pages already read before using the app
        public TreeMap<String, Integer> log = new TreeMap<>(); // yyyy-MM-dd -> pages

        public int read() {
            int s = startRead;
            for (int v : log.values()) s += v;
            return s;
        }

        public int remaining() {
            return Math.max(0, total - read());
        }

        public int pagesOn(String day) {
            Integer v = log.get(day);
            return v == null ? 0 : v;
        }

        public int activeDays() {
            int c = 0;
            for (int v : log.values()) if (v > 0) c++;
            return c;
        }

        public void add(String day, int pages) {
            setDay(day, pagesOn(day) + pages);
        }

        public void setDay(String day, int pages) {
            if (pages <= 0) log.remove(day);
            else log.put(day, pages);
        }

        /** Page you had reached at the START of this day (= where you stopped before it). */
        public int stopBefore(String day) {
            int s = startRead;
            for (java.util.Map.Entry<String, Integer> e : log.headMap(day, false).entrySet()) s += e.getValue();
            return s;
        }

        /** Page you stopped at at the END of this day. */
        public int stopAt(String day) {
            return stopBefore(day) + pagesOn(day);
        }

        /** Highest page you can enter for this day (the next logged day's stop, or the book's end). */
        public int maxStop(String day) {
            String nk = log.higherKey(day);
            int m = nk == null ? Integer.MAX_VALUE : stopAt(nk);
            return total > 0 ? Math.min(m, total) : m;
        }

        /**
         * You tell the app the page you stopped at on this day. Pages read that day =
         * that page minus where you stopped before. Entering again replaces the old value.
         * Later days keep their own stop pages. Returns false if the page is impossible.
         */
        public boolean setStop(String day, int page) {
            int prev = stopBefore(day);
            if (page < prev || page > maxStop(day)) return false;
            String nk = log.higherKey(day);
            int nextStop = nk == null ? 0 : stopAt(nk);
            setDay(day, page - prev);
            if (nk != null) setDay(nk, nextStop - page);
            return true;
        }

        /** Remove a day; the next logged day absorbs its pages so later stop pages stay the same. */
        public void removeDay(String day) {
            int p = pagesOn(day);
            String nk = log.higherKey(day);
            log.remove(day);
            if (nk != null) log.put(nk, pagesOn(nk) + p);
        }
    }

    private final SharedPreferences sp;
    private final List<Book> books = new ArrayList<>();
    private int current;

    public BookStore(Context ctx) {
        sp = ctx.getSharedPreferences("reading", Context.MODE_PRIVATE);
        load();
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public List<Book> all() {
        return books;
    }

    public int currentIndex() {
        return books.isEmpty() ? -1 : current;
    }

    public Book current() {
        if (books.isEmpty()) return null;
        if (current < 0 || current >= books.size()) current = 0;
        return books.get(current);
    }

    public void setCurrent(int i) {
        current = i;
        save();
    }

    public void addBook(Book b) {
        books.add(b);
        current = books.size() - 1;
        save();
    }

    public void deleteCurrent() {
        if (books.isEmpty()) return;
        books.remove(current());
        current = 0;
        save();
    }

    private void load() {
        books.clear();
        try {
            JSONArray arr = new JSONArray(sp.getString("books", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Book b = new Book();
                b.name = o.optString("name");
                b.total = o.optInt("total");
                b.startRead = o.optInt("startRead");
                JSONObject lg = o.optJSONObject("log");
                if (lg != null) {
                    Iterator<String> it = lg.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        b.log.put(k, lg.optInt(k));
                    }
                }
                books.add(b);
            }
        } catch (JSONException ignored) {
        }
        current = sp.getInt("current", 0);
    }

    public void save() {
        JSONArray arr = new JSONArray();
        try {
            for (Book b : books) {
                JSONObject o = new JSONObject();
                o.put("name", b.name);
                o.put("total", b.total);
                o.put("startRead", b.startRead);
                JSONObject lg = new JSONObject();
                for (String k : b.log.keySet()) lg.put(k, (int) b.log.get(k));
                o.put("log", lg);
                arr.put(o);
            }
        } catch (JSONException ignored) {
        }
        sp.edit().putString("books", arr.toString()).putInt("current", current).apply();
    }
}
