package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Fila persistente de operações a enviar para o Supabase.
 *
 * Alterações face à versão anterior:
 *  - Um único lock estático (LOCK): várias Activities criam instâncias diferentes desta classe e,
 *    com "synchronized" por instância, duas threads podiam processar/gravar a fila em simultâneo
 *    (operações enviadas duas vezes ou perdidas).
 *  - Operações com erro permanente (HTTP 4xx) deixam de bloquear a fila para sempre: depois de
 *    MAX_TENTATIVAS são descartadas (com log de erro). Erros de rede/sessão mantêm a operação.
 *  - Novas operações: PROJETO_ATUALIZAR (nome/data de entrega) e FAVORITO.
 */
public class FilaPendentes {

    private static final String TAG = "FilaPendentes";
    private static final String PREF_NAME = "fila_pendentes_prefs";
    private static final String KEY_OPERACOES = "operacoes_json";

    private static final Object LOCK = new Object();
    private static final int MAX_TENTATIVAS = 5;

    private static final String TIPO_EQUIPA_CRIAR = "EQUIPA_CRIAR";
    private static final String TIPO_EQUIPA_EDITAR = "EQUIPA_EDITAR";
    private static final String TIPO_EQUIPA_ELIMINAR = "EQUIPA_ELIMINAR";

    private static final String TIPO_PROJETO_CRIAR = "PROJETO_CRIAR";
    private static final String TIPO_PROJETO_EDITAR = "PROJETO_EDITAR";
    private static final String TIPO_PROJETO_ELIMINAR = "PROJETO_ELIMINAR";
    private static final String TIPO_PROJETO_ATUALIZAR = "PROJETO_ATUALIZAR";

    private static final String TIPO_ITEM_CRIAR = "ITEM_CRIAR";
    private static final String TIPO_ITEM_EDITAR = "ITEM_EDITAR";
    private static final String TIPO_ITEM_CONCLUIDO = "ITEM_CONCLUIDO";
    private static final String TIPO_ITEM_ELIMINAR = "ITEM_ELIMINAR";

    private static final String TIPO_ASSOC_ADICIONAR = "ASSOC_ADICIONAR";
    private static final String TIPO_ASSOC_REMOVER = "ASSOC_REMOVER";

    private static final String TIPO_FAVORITO = "FAVORITO";

    public interface OperacaoSender {
        void enviarEquipa(String nomeEquipa) throws Exception;
        void editarEquipa(String nomeAntigo, String novoNome) throws Exception;
        void eliminarEquipa(String nomeEquipa) throws Exception;

        void enviarProjeto(int idEquipa, String nomeProjeto) throws Exception;
        void editarProjeto(int idEquipa, String nomeAntigo, String novoNome) throws Exception;
        void eliminarProjeto(int idEquipa, String nomeProjeto) throws Exception;
        /** Envia nome + data de entrega actuais (lidos do Room) do projeto. */
        void atualizarProjeto(int idProjeto, String nomeAntigo) throws Exception;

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

        /** tabela: "tecido" (chave = nome), "molde" (chave = path_documento_pdf) ou "cor" (chave = codigo_hex). */
        void atualizarFavorito(String tabela, String chave, boolean favorito) throws Exception;
    }

    private final SharedPreferences prefs;

    public FilaPendentes(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------
    // Acesso à fila (chamar sempre com LOCK)
    // ------------------------------------------------------------------

    private JSONArray carregarArray() {
        String raw = prefs.getString(KEY_OPERACOES, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            Log.e(TAG, "Erro ao ler fila JSON; a reiniciar fila vazia.", e);
            return new JSONArray();
        }
    }

    private void guardarArray(JSONArray array) {
        prefs.edit().putString(KEY_OPERACOES, array.toString()).apply();
    }

    private void enfileirar(JSONObject op) {
        synchronized (LOCK) {
            JSONArray array = carregarArray();
            array.put(op);
            guardarArray(array);
        }
    }

    /**
     * Leitura sem LOCK de propósito: é chamada com o lock do sincronizador tomado, e o
     * processarPendentes (que segura o LOCK da fila) chama o sincronizador -> tomar o LOCK
     * aqui criaria um deadlock. Ler SharedPreferences é thread-safe.
     */
    public boolean temPendentes() {
        return carregarArray().length() > 0;
    }

    // ------------------------------------------------------------------
    // Equipas
    // ------------------------------------------------------------------

    public void adicionarEquipaPendente(String nomeEquipa) {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_CRIAR);
            op.put("nome", nomeEquipa.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEditarEquipaPendente(String nomeAntigo, String novoNome) {
        if (novoNome == null || novoNome.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_EDITAR);
            op.put("nome_antigo", nomeAntigo != null ? nomeAntigo.trim() : "");
            op.put("novo_nome", novoNome.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEliminarEquipaPendente(String nomeEquipa) {
        if (nomeEquipa == null || nomeEquipa.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_EQUIPA_ELIMINAR);
            op.put("nome", nomeEquipa.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Projetos
    // ------------------------------------------------------------------

    public void adicionarProjetoPendente(int idEquipa, String nomeProjeto) {
        if (idEquipa <= 0 || nomeProjeto == null || nomeProjeto.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_CRIAR);
            op.put("id_equipa", idEquipa);
            op.put("nome", nomeProjeto.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEditarProjetoPendente(int idEquipa, String nomeAntigo, String novoNome) {
        if (idEquipa <= 0 || novoNome == null || novoNome.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_EDITAR);
            op.put("id_equipa", idEquipa);
            op.put("nome_antigo", nomeAntigo != null ? nomeAntigo.trim() : "");
            op.put("novo_nome", novoNome.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEliminarProjetoPendente(int idEquipa, String nomeProjeto) {
        if (idEquipa <= 0 || nomeProjeto == null || nomeProjeto.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_PROJETO_ELIMINAR);
            op.put("id_equipa", idEquipa);
            op.put("nome", nomeProjeto.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    /**
     * Pede o reenvio do estado actual do projeto (nome + data de entrega).
     * Só guarda uma operação por projeto: o sender lê sempre o estado mais recente do Room.
     */
    public void adicionarAtualizarProjetoPendente(int idProjeto, String nomeAntigo) {
        if (idProjeto <= 0) return;
        synchronized (LOCK) {
            JSONArray array = carregarArray();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o != null && TIPO_PROJETO_ATUALIZAR.equals(o.optString("tipo"))
                        && o.optInt("id_projeto", -1) == idProjeto) {
                    return; // já existe; mantém o nome_antigo original
                }
            }
            try {
                JSONObject op = new JSONObject();
                op.put("tipo", TIPO_PROJETO_ATUALIZAR);
                op.put("id_projeto", idProjeto);
                op.put("nome_antigo", nomeAntigo != null ? nomeAntigo.trim() : "");
                array.put(op);
                guardarArray(array);
            } catch (JSONException ignored) {
            }
        }
    }

    // ------------------------------------------------------------------
    // Itens
    // ------------------------------------------------------------------

    public void adicionarItemPendente(int idProjeto, String conteudo, boolean concluido) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_CRIAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            op.put("concluido", concluido);
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEditarItemPendente(int idProjeto, String conteudoAntigo, String novoConteudo) {
        if (idProjeto <= 0 || novoConteudo == null || novoConteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_EDITAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo_antigo", conteudoAntigo != null ? conteudoAntigo.trim() : "");
            op.put("novo_conteudo", novoConteudo.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarConcluidoItemPendente(int idProjeto, String conteudo, boolean concluido) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_CONCLUIDO);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            op.put("concluido", concluido);
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarEliminarItemPendente(int idProjeto, String conteudo) {
        if (idProjeto <= 0 || conteudo == null || conteudo.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_ITEM_ELIMINAR);
            op.put("id_projeto", idProjeto);
            op.put("conteudo", conteudo.trim());
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Associações e favoritos
    // ------------------------------------------------------------------

    public void adicionarAssociacaoPendente(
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
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    public void adicionarFavoritoPendente(String tabela, String chave, boolean favorito) {
        if (tabela == null || tabela.trim().isEmpty() || chave == null || chave.trim().isEmpty()) return;
        try {
            JSONObject op = new JSONObject();
            op.put("tipo", TIPO_FAVORITO);
            op.put("tabela", tabela.trim());
            op.put("chave", chave.trim());
            op.put("favorito", favorito);
            enfileirar(op);
        } catch (JSONException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Processamento
    // ------------------------------------------------------------------

    /**
     * Envia as operações pela ordem em que foram guardadas. Pára na primeira que falhar
     * (para preservar a ordem), mantém essa e as seguintes na fila e relança o erro.
     * Erros permanentes (HTTP 4xx) são contados e a operação é descartada após MAX_TENTATIVAS.
     */
    public void processarPendentes(OperacaoSender sender) throws Exception {
        if (sender == null) return;
        synchronized (LOCK) {
            JSONArray atual = carregarArray();
            if (atual.length() == 0) return;

            List<JSONObject> restantes = new ArrayList<>();
            Exception primeiroErro = null;

            for (int i = 0; i < atual.length(); i++) {
                JSONObject op = atual.optJSONObject(i);
                if (op == null) continue;

                if (primeiroErro != null) {
                    restantes.add(op);
                    continue;
                }

                try {
                    executar(sender, op);
                } catch (Exception e) {
                    if (ehErroPermanente(e)) {
                        int tentativas = op.optInt("tentativas", 0) + 1;
                        if (tentativas >= MAX_TENTATIVAS) {
                            Log.e(TAG, "Operação descartada após " + tentativas + " tentativas: "
                                    + op + " -> " + e.getMessage(), e);
                            continue; // descarta e segue para a próxima
                        }
                        try {
                            op.put("tentativas", tentativas);
                        } catch (JSONException ignored) {
                        }
                    }
                    Log.w(TAG, "Operação falhou (fica na fila): " + op + " -> " + e.getMessage());
                    restantes.add(op);
                    primeiroErro = e;
                }
            }

            JSONArray novo = new JSONArray();
            for (JSONObject o : restantes) {
                novo.put(o);
            }
            guardarArray(novo);

            if (primeiroErro != null) {
                throw primeiroErro;
            }
        }
    }

    private boolean ehErroPermanente(Exception e) {
        String msg = e.getMessage();
        return msg != null && msg.matches("(?s)HTTP (400|404|405|409|410|422).*");
    }

    private void executar(OperacaoSender sender, JSONObject op) throws Exception {
        String tipo = op.optString("tipo", "");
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
            case TIPO_PROJETO_ATUALIZAR:
                sender.atualizarProjeto(op.optInt("id_projeto", -1), op.optString("nome_antigo", ""));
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
            case TIPO_FAVORITO:
                sender.atualizarFavorito(
                        op.optString("tabela", ""),
                        op.optString("chave", ""),
                        op.optBoolean("favorito", false)
                );
                break;
            default:
                Log.w(TAG, "Tipo de operação desconhecido ignorado: " + tipo);
                break;
        }
    }
}
