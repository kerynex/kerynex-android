package io.github.kerynex.android.core;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

final class KerynexNative {
  static {
    System.loadLibrary("kerynex");
  }

  private KerynexNative() {}

  private static native byte[] invoke(final long ticket, final byte[] data);

  static native void cancel(final long ticket);

  static JSONObject call(final long ticket, final JSONObject request) throws JSONException, CoreException {
    final byte[] data = request.toString()
      .getBytes(StandardCharsets.UTF_8);
    final byte[] response = invoke(ticket, data);
    final JSONObject result = new JSONObject(new String(response, StandardCharsets.UTF_8));
    if (result.has("error")) {
      final JSONObject detail = result.optJSONObject("metadata");
      final Map<String, String> metadata = new HashMap<>();
      if (null != detail) {
        final Iterator<String> keys = detail.keys();
        while (keys.hasNext()) {
          final String key = keys.next();
          metadata.put(key, detail.getString(key));
        }
      }
      throw new CoreException(errorCode(result.getString("error")), result.optString("reason"), null,
        result.optInt("businessCode"), metadata);
    }
    return result;
  }

  private static CoreCode errorCode(final String name) {
    for (final CoreCode code : CoreCode.values()) {
      if (name.equalsIgnoreCase(code.name())) {
        return code;
      }
    }
    return CoreCode.UNKNOWN;
  }
}
