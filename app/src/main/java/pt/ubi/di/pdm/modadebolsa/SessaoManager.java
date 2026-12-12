package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.SharedPreferences;

public class SessaoManager {

    private static final String PREF_NAME = "ModaDeBolsa_Sessao";
    private static final String KEY_ID_UTILIZADOR_ATIVO = "id_utilizador_ativo";
    private static final String KEY_ACCESS_TOKEN = "supabase_access_token";
    private static final String KEY_REFRESH_TOKEN = "supabase_refresh_token";
    private static final int ID_INVALIDO = -1;

    private final SharedPreferences prefs;

    public SessaoManager(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void definirUtilizadorAtivo(int idUtilizador) {
        prefs.edit().putInt(KEY_ID_UTILIZADOR_ATIVO, idUtilizador).apply();
    }

    public int obterUtilizadorAtivo() {
        return prefs.getInt(KEY_ID_UTILIZADOR_ATIVO, ID_INVALIDO);
    }

    public boolean temUtilizadorAtivo() {
        return obterUtilizadorAtivo() != ID_INVALIDO;
    }

    public void definirAccessToken(String token) {
        prefs.edit().putString(KEY_ACCESS_TOKEN, token).apply();
    }

    public String obterAccessToken() {
        return prefs.getString(KEY_ACCESS_TOKEN, null);
    }

    public void definirRefreshToken(String token) {
        prefs.edit().putString(KEY_REFRESH_TOKEN, token).apply();
    }

    public String obterRefreshToken() {
        return prefs.getString(KEY_REFRESH_TOKEN, null);
    }

    public void terminarSessao() {
        prefs.edit()
                .remove(KEY_ID_UTILIZADOR_ATIVO)
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .apply();
    }
}