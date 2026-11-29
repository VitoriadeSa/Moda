package pt.ubi.di.pdm.modadebolsa.ui;

import android.app.Activity;
import android.content.Context;

import androidx.appcompat.app.AlertDialog;

import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.ProjetoComEquipa;
import pt.ubi.di.pdm.modadebolsa.data.repository.ProjetoRepository;

// Diálogo "Adicionar a que projeto?" com os projetos do utilizador atual.
// Serve para moldes, tecidos e cores: quem o usa só indica o que fazer com o projeto escolhido.
public final class SeletorProjeto {

    // AJUSTA: onde guardas o utilizador autenticado (mesmo critério da ColaboracaoActivity).
    // Sem sessão (-1) mostra todos os projetos, o que ajuda a testar.
    private static final String PREFS_SESSAO = "sessao";
    private static final String CHAVE_ID_UTILIZADOR = "idUtilizador";

    private SeletorProjeto() {
    }

    public interface OnProjetoEscolhido {
        void onEscolhido(ProjetoComEquipa projeto);
    }

    public static void mostrar(Activity activity, ProjetoRepository repository,
                               OnProjetoEscolhido aoEscolher) {
        int idUtilizador = activity.getSharedPreferences(PREFS_SESSAO, Context.MODE_PRIVATE)
                .getInt(CHAVE_ID_UTILIZADOR, -1);

        // Os callbacks dos repositories correm em thread de fundo
        ProjetoRepository.OnListaProjetosComEquipaCallback callback =
                lista -> activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        mostrarDialogo(activity, lista, aoEscolher);
                    }
                });

        if (idUtilizador != -1) {
            repository.obterProjetosDoUtilizador(idUtilizador, callback);
        } else {
            repository.obterTodosComEquipa(callback);
        }
    }

    private static void mostrarDialogo(Activity activity, List<ProjetoComEquipa> projetos,
                                       OnProjetoEscolhido aoEscolher) {
        if (projetos == null || projetos.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle("Adicionar a um projeto")
                    .setMessage("Ainda não tens projetos. Cria um primeiro numa equipa.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        String[] rotulos = new String[projetos.size()];
        for (int i = 0; i < rotulos.length; i++) {
            rotulos[i] = projetos.get(i).rotulo();
        }

        new AlertDialog.Builder(activity)
                .setTitle("Adicionar a que projeto?")
                .setItems(rotulos, (dialog, posicao) ->
                        aoEscolher.onEscolhido(projetos.get(posicao)))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // Mensagem a mostrar depois de adicionar (id = -1: já estava no projeto)
    public static String mensagem(long id, ProjetoComEquipa projeto, String item) {
        return id == -1
                ? item + " já está em \"" + projeto.nomeProjeto + "\"."
                : item + " adicionado a \"" + projeto.nomeProjeto + "\".";
    }
}