package pt.ubi.di.pdm.modadebolsa.data.repository;

import java.util.List;
import java.util.concurrent.ExecutorService;

import pt.ubi.di.pdm.modadebolsa.data.Equipa;
import pt.ubi.di.pdm.modadebolsa.data.MembroEquipa;
import pt.ubi.di.pdm.modadebolsa.data.Utilizador;
import pt.ubi.di.pdm.modadebolsa.data.dao.EquipaDao;

public class EquipaRepository {

    public interface OnIdCallback {
        void onResultado(long id);
    }

    public interface OnEquipaCallback {
        void onResultado(Equipa equipa);
    }

    public interface OnListaEquipasCallback {
        void onResultado(List<Equipa> equipas);
    }

    public interface OnListaMembrosCallback {
        void onResultado(List<Utilizador> membros);
    }

    public interface OnSucessoCallback {
        void onResultado(boolean sucesso);
    }

    private final EquipaDao equipaDao;
    private final ExecutorService executor;

    public EquipaRepository(EquipaDao equipaDao) {
        this.equipaDao = equipaDao;
        this.executor = DatabaseExecutor.getExecutor();
    }

    public long inserirSync(Equipa equipa) {
        if (equipa == null) {
            return -1L;
        }
        return equipaDao.inserir(equipa);
    }

    public void inserir(Equipa equipa, OnIdCallback callback) {
        executor.execute(() -> {
            long id = inserirSync(equipa);
            if (callback != null) {
                callback.onResultado(id);
            }
        });
    }

    public void obterPorId(int idEquipa, OnEquipaCallback callback) {
        executor.execute(() -> {
            Equipa equipa = equipaDao.obterPorId(idEquipa);
            if (callback != null) {
                callback.onResultado(equipa);
            }
        });
    }

    public void obterTodas(OnListaEquipasCallback callback) {
        executor.execute(() -> {
            List<Equipa> lista = equipaDao.obterTodas();
            if (callback != null) {
                callback.onResultado(lista);
            }
        });
    }

    public void obterPorUtilizador(int idUtilizador, OnListaEquipasCallback callback) {
        executor.execute(() -> {
            List<Equipa> lista = equipaDao.obterPorUtilizador(idUtilizador);
            if (callback != null) {
                callback.onResultado(lista);
            }
        });
    }

    public void atualizarNome(int idEquipa, String novoNome, OnSucessoCallback callback) {
        executor.execute(() -> {
            equipaDao.atualizarNome(idEquipa, novoNome);
            if (callback != null) {
                callback.onResultado(true);
            }
        });
    }

    public void eliminar(Equipa equipa, OnSucessoCallback callback) {
        executor.execute(() -> {
            if (equipa != null) {
                equipaDao.eliminar(equipa);
            }
            if (callback != null) {
                callback.onResultado(true);
            }
        });
    }

    public void adicionarMembro(int idUtilizador, int idEquipa, OnIdCallback callback) {
        executor.execute(() -> {
            long id = equipaDao.adicionarMembro(new MembroEquipa(idUtilizador, idEquipa));
            if (callback != null) {
                callback.onResultado(id);
            }
        });
    }

    public void removerMembro(int idUtilizador, int idEquipa, OnSucessoCallback callback) {
        executor.execute(() -> {
            equipaDao.removerMembro(idUtilizador, idEquipa);
            if (callback != null) {
                callback.onResultado(true);
            }
        });
    }

    public void obterMembros(int idEquipa, OnListaMembrosCallback callback) {
        executor.execute(() -> {
            List<Utilizador> membros = equipaDao.obterMembros(idEquipa);
            if (callback != null) {
                callback.onResultado(membros);
            }
        });
    }
}