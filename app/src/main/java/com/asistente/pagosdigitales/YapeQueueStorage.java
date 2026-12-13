package com.asistente.pagosdigitales;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class YapeQueueStorage {
    private final SharedPreferences prefs;

    public YapeQueueStorage(Context context) {
        this.prefs = context.getSharedPreferences("yape_cola", Context.MODE_PRIVATE);
    }

    public void encolar(String notificacion, String remitente, String monto) {
        try {
            JSONArray array = new JSONArray(prefs.getString("pendientes", "[]"));
            JSONObject item = new JSONObject();
            item.put("notificacion", notificacion != null ? notificacion : "");
            item.put("remitente", remitente != null ? remitente : "");
            item.put("monto", monto != null ? monto : "");
            array.put(item);
            prefs.edit().putString("pendientes", array.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public JSONObject obtenerPrimero() {
        try {
            JSONArray array = new JSONArray(prefs.getString("pendientes", "[]"));
            return array.length() > 0 ? array.optJSONObject(0) : null;
        } catch (JSONException e) {
            return null;
        }
    }

    public void eliminarPrimero() {
        try {
            JSONArray array = new JSONArray(prefs.getString("pendientes", "[]"));
            if (array.length() == 0) return;
            JSONArray nueva = new JSONArray();
            for (int i = 1; i < array.length(); i++) {
                nueva.put(array.get(i));
            }
            prefs.edit().putString("pendientes", nueva.toString()).apply();
        } catch (JSONException ignored) {}
    }
}
