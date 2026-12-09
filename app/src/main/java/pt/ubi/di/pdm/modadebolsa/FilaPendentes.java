package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class FilaPendentes {

    private static final String TAG = "FilaPendentes";
    private static final String PREF_NAME = "fila_pendentes_prefs";
    private static final String KEY_OPERACOES = "operacoes_json";

    private static final String TIPO_EQUIPA_CRIAR = "EQUIPA_CRIAR";
    private static final String TIPO_EQUIPA_EDITAR = "EQUIPA_EDITAR";
    private static final String TIPO_EQUIPA_ELIMINAR = "EQUIPA_ELIMINAR";

    private static final String TIPO_PROJETO_CRIAR = "PROJETO_CRIAR";
    private static final String TIPO_PROJETO_EDITAR = "PROJETO_EDITAR";
    private static final String TIPO_PROJETO_ELIMINAR = "PROJETO_ELIMINAR";

    private static final String TIPO_ITEM_CRIAR = "ITEM_CRIAR";
    private static final String TIPO_ITEM_EDITAR = "ITEM_EDITAR";
    private static final String TIPO_ITEM_CONCLUIDO = "ITEM_CONCLUIDO";
    private static final String TIPO_ITEM_ELIMINAR = "ITEM_ELIMINAR";

    private static final String TIPO_ASSOC_ADICIONAR = "ASSOC_ADICIONAR";
    private static final String TIPO_ASSOC_REMOVER = "ASSOC_REMOVER";

    public interface OperacaoSender {
        void enviarEquipa(String nomeEquipa) throws Exception;
        void editarEquipa(String nomeAntigo, String novoNome) throws Exception;
        void eliminarEquipa(String nomeEquipa) throws Exception;

        void enviarProjeto(int idEquipa, String nomeProjeto) throws Exception;
        void editarProjeto(int idEquipa, String nomeAntigo, String novoNome) throws Exception;
        void eliminarProjeto(int idEquipa, String nomeProjeto) throws Exception;

        void enviarItem(int idProjeto, String conteudo, boolean concluido) throws Exception;
        void editarItem(int idProjeto, String conteudoAntigo, String novoConteudo) throws Exception;
        void atualizarConcluidoItem(int idProjeto, String conteudo, boolean concluido) throws Exception;
        void eliminarItem(int idProjeto, String conteudo) throws Exception;

        void alterarAssociacao(
                boolean adicionar,
                int idProjeto,
                String tabelaAssociacao,
                String colunaFilho,
                String chaveLocal
        ) throws Exception;
    }

    private final SharedPreferences prefs;

    public FilaPendentes(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private synchronized JSONArray carregarArray() {
        String raw = prefs.getString(KEY_OPERACOES, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            Log.e(TAG, "Erro ao ler fila JSON; a reiniciar fila vazia.", e);
            return new JSONArray();
        }
    }

    private synchronized void guardarArray(JSONArray array) {
        prefs.edit().putString(KEY_OPERACOES, array.toString()).apply();
    }

    private synchronized void adicionarOperacao(JSONObject op) {
        JSONArray array = carregarArray();
        array.put(op);
        guardarArray(array);
    }

    public synchronized void adicionarEquipaPendente(String nomeEquipa) {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_CRIAR);
            op.put("nome", nomeEquipa.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEditarEquipaPendente(String nomeAntigo, String novoNome) {
        if (novoNome == null || novoNome.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_EDITAR);
            op.put("nome_antigo", nomeAntigo != null ? nomeAntigo.trim() : "");
            op.put("novo_nome", novoNome.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEliminarEquipaPendente(String nomeEquipa) {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_ELIMINAR);
            op.put("nome", nomeEquipa.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarProjetoPendente(int idEquipa, String nomeProjeto) {
        if (idEquipa <= 0 || nomeProjeto == null || nomeProjeto.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_CRIAR);
            op.put("id_equipa", idEquipa);
            op.put("nome", nomeProjeto.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEditarProjetoPendente(int idEquipa, String nomeAntigo, String novoNome) {
        if (idEquipa <= 0 || novoNome == null || novoNome.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_EDITAR);
            op.put("id_equipa", idEquipa);
            op.put("nome_antigo", nomeAntigo != null ? nomeAntigo.trim() : "");
            op.put("novo_nome", novoNome.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEliminarProjetoPendente(int idEquipa, String nomeProjeto) {
        if (idEquipa <= 0 || nomeProjeto == null || nomeProjeto.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_ELIMINAR);
            op.put("id_equipa", idEquipa);
            op.put("nome", nomeProjeto.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarItemPendente(int idProjeto, String conteudo, boolean concluido) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_CRIAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            op.put("concluido", concluido);
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEditarItemPendente(int idProjeto, String conteudoAntigo, String novoConteudo) {
        if (idProjeto <= 0 || novoConteudo == null || novoConteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_EDITAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo_antigo", conteudoAntigo != null ? conteudoAntigo.trim() : "");
            op.put("novo_conteudo", novoConteudo.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarConcluidoItemPendente(int idProjeto, String conteudo, boolean concluido) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_CONCLUIDO);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            op.put("concluido", concluido);
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarEliminarItemPendente(int idProjeto, String conteudo) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_ELIMINAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void adicionarAssociacaoPendente(
            boolean adicionar,
            int idProjeto,
            String tabelaAssociacao,
            String colunaFilho,
            String chaveLocal
    ) {
        if (idProjeto <= 0 || tabelaAssociacao == null || colunaFilho == null
                || chaveLocal == null || chaveLocal.trim().isEmpty()) {
            return;
        }
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", adicionar ? TIPO_ASSOC_ADICIONAR : TIPO_ASSOC_REMOVER);
            op.put("id_projeto", idProjeto);
            op.put("tabela_assoc", tabelaAssociacao.trim());
            op.put("coluna_filho", colunaFilho.trim());
            op.put("chave_local", chaveLocal.trim());
            adicionarOperacao(op);
        } catch (JSONException ignored) {
        }
    }

    public synchronized void processarPendentes(OperacaoSender sender) throws Exception {
        if (sender == null) return;
        JSONArray atual = carregarArray();
        if (atual.length() == 0) return;

        List<JSONObject> porProcessar = new ArrayList<>();
        for (int i = 0; i < atual.length(); i++) {
            JSONObject obj = atual.optJSONObject(i);
            if (obj != null) {
                porProcessar.add(obj);
            }
        }

        int indiceFalha = -1;
        Exception erroFalha = null;

        for (int i = 0; i < porProcessar.size(); i++) {
            JSONObject op = porProcessar.get(i);
            String tipo = op.optString("tipo", "");
            try {
                switch (tipo) {
                    case TIPO_EQUIPA_CRIAR:
                        sender.enviarEquipa(op.optString("nome", ""));
                        break;
                    case TIPO_EQUIPA_EDITAR:
                        sender.editarEquipa(op.optString("nome_antigo", ""), op.optString("novo_nome", ""));
                        break;
                    case TIPO_EQUIPA_ELIMINAR:
                        sender.eliminarEquipa(op.optString("nome", ""));
                        break;
                    case TIPO_PROJETO_CRIAR:
                        sender.enviarProjeto(op.optInt("id_equipa", -1), op.optString("nome", ""));
                        break;
                    case TIPO_PROJETO_EDITAR:
                        sender.editarProjeto(
                                op.optInt("id_equipa", -1),
                                op.optString("nome_antigo", ""),
                                op.optString("novo_nome", "")
                        );
                        break;
                    case TIPO_PROJETO_ELIMINAR:
                        sender.eliminarProjeto(op.optInt("id_equipa", -1), op.optString("nome", ""));
                        break;
                    case TIPO_ITEM_CRIAR:
                        sender.enviarItem(
                                op.optInt("id_projeto", -1),
                                op.optString("conteudo", ""),
                                op.optBoolean("concluido", false)
                        );
                        break;
                    case TIPO_ITEM_EDITAR:
                        sender.editarItem(
                                op.optInt("id_projeto", -1),
                                op.optString("conteudo_antigo", ""),
                                op.optString("novo_conteudo", "")
                        );
                        break;
                    case TIPO_ITEM_CONCLUIDO:
                        sender.atualizarConcluidoItem(
                                op.optInt("id_projeto", -1),
                                op.optString("conteudo", ""),
                                op.optBoolean("concluido", false)
                        );
                        break;
                    case TIPO_ITEM_ELIMINAR:
                        sender.eliminarItem(op.optInt("id_projeto", -1), op.optString("conteudo", ""));
                        break;
                    case TIPO_ASSOC_ADICIONAR:
                        sender.alterarAssociacao(
                                true,
                                op.optInt("id_projeto", -1),
                                op.optString("tabela_assoc", ""),
                                op.optString("coluna_filho", ""),
                                op.optString("chave_local", "")
                        );
                        break;
                    case TIPO_ASSOC_REMOVER:
                        sender.alterarAssociacao(
                                false,
                                op.optInt("id_projeto", -1),
                                op.optString("tabela_assoc", ""),
                                op.optString("coluna_filho", ""),
                                op.optString("chave_local", "")
                        );
                        break;
                    default:
                        Log.w(TAG, "Tipo de operação desconhecido ignorado: " + tipo);
                        break;
                }
            } catch (Exception e) {
                indiceFalha = i;
                erroFalha = e;
                break;
            }
        }

        JSONArray restante = new JSONArray();
        if (indiceFalha == -1) {
            guardarArray(restante);
        } else {
            for (int i = indiceFalha; i < porProcessar.size(); i++) {
                restante.put(porProcessar.get(i));
            }
            guardarArray(restante);
            throw erroFalha;
        }
    }
}