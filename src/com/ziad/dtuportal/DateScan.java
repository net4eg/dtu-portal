package com.ziad.dtuportal;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads dates off a portal page the user opened. It is a text scan, not a promise: it only
 * reports what it found, and the user decides which of those become reminders.
 */
final class DateScan {

    static final class Candidate {
        String title = "";
        String dateText = "";
        String timeText = "";
        long at;
    }

    private static final Pattern D_M_Y =
            Pattern.compile("(\\d{1,2})[./\\-](\\d{1,2})[./\\-](\\d{2,4})");
    private static final Pattern Y_M_D =
            Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern TIME = Pattern.compile("([01]?\\d|2[0-3]):([0-5]\\d)");

    /** Runs inside the page and returns a JSON array of {title, date, time}. */
    static final String SCRIPT = "(function(){var out=[];var seen={};"
            + "var text=document.body?document.body.innerText:'';"
            + "var lines=text.split(/\\n+/).map(function(l){return l.replace(/\\s+/g,' ').trim();})"
            + ".filter(function(l){return l.length>1;});"
            + "var dre=/\\b(\\d{1,2})[\\/\\.\\-](\\d{1,2})[\\/\\.\\-](\\d{2,4})\\b|\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b/;"
            + "var tre=/\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b/;"
            + "for(var i=0;i<lines.length;i++){var l=lines[i];var m=l.match(dre);if(!m)continue;"
            + "var t=l.match(tre);"
            + "var title=l.replace(dre,' ').replace(tre,' ').replace(/[\\s:,\\-\\|]+/g,' ').trim();"
            + "if(title.length<3){title=i>0?lines[i-1].slice(0,80):'';}"
            + "if(title.length<3)continue;"
            + "var key=title.toLowerCase()+'|'+m[0];if(seen[key])continue;seen[key]=1;"
            + "out.push({title:title.slice(0,90),date:m[0],time:t?t[0]:''});"
            + "if(out.length>=15)break;}"
            + "return JSON.stringify(out);})()";

    private DateScan() {
    }

    /** Turns the WebView answer into candidates. Anything unparseable is dropped. */
    static List<Candidate> parse(String rawResult) {
        List<Candidate> out = new ArrayList<Candidate>();
        try {
            Object inner = new JSONTokener(rawResult).nextValue();
            String json = inner instanceof String ? (String) inner : rawResult;
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Candidate c = new Candidate();
                c.title = o.optString("title", "").trim();
                c.dateText = o.optString("date", "").trim();
                c.timeText = o.optString("time", "").trim();
                c.at = toMillis(c.dateText, c.timeText);
                if (c.at > 0 && c.title.length() > 0) {
                    out.add(c);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static long toMillis(String date, String time) {
        int day = -1;
        int month = -1;
        int year = -1;
        Matcher ymd = Y_M_D.matcher(date);
        Matcher dmy = D_M_Y.matcher(date);
        if (ymd.find()) {
            year = parseInt(ymd.group(1));
            month = parseInt(ymd.group(2));
            day = parseInt(ymd.group(3));
        } else if (dmy.find()) {
            int first = parseInt(dmy.group(1));
            int second = parseInt(dmy.group(2));
            year = parseInt(dmy.group(3));
            // The portal writes day first; only swap when that is the only reading.
            if (first > 12 && second <= 12) {
                day = first;
                month = second;
            } else if (second > 12 && first <= 12) {
                day = second;
                month = first;
            } else {
                day = first;
                month = second;
            }
        }
        if (year < 100) {
            year += 2000;
        }
        if (day < 1 || day > 31 || month < 1 || month > 12 || year < 2000 || year > 2100) {
            return 0L;
        }
        int hour = 9;
        int minute = 0;
        Matcher t = TIME.matcher(time == null ? "" : time);
        if (t.find()) {
            hour = parseInt(t.group(1));
            minute = parseInt(t.group(2));
        }
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, month - 1);
        c.set(Calendar.DAY_OF_MONTH, day);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return -1;
        }
    }
}
