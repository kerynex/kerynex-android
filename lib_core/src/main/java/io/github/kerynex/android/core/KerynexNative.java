package io.github.kerynex.android.core;

import java.nio.charset.StandardCharsets;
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
      throw new CoreException(errorCode(result.getString("error")), result.optString("reason"), null);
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
