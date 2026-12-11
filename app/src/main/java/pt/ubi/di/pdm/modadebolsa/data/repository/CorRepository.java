
package pt.ubi.di.pdm.modadebolsa.data.repository;

import android.net.DnsResolver;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.Item;
import pt.ubi.di.pdm.modadebolsa.data.dao.CorDao;

public class CorRepository {

    private final CorDao corDao;
    private final ExecutorService executorService;

    public CorRepository(CorDao dao) {
        this.corDao = dao;
        this.executorService = DatabaseExecutor.getExecutor();    }

    // Inserir cor
    public void inserir(Cor cor, OnInsertCallback callback) {
        executorService.execute(() -> {
            long id = corDao.inserir(cor);

            if (callback != null) {
                callback.onResult(id);
            }
        });
    }

    // Obter cor pelo código hex
    public void obterPorHex(String codigoHex, OnCorCallback callback) {
        executorService.execute(() -> {
            Cor cor = corDao.obterPorHex(codigoHex);

            if (callback != null) {
                callback.onResult(cor);
            }
        });
    }

    // Obter cor por ID
    public void obterPorId(int id, OnCorCallback callback) {
        executorService.execute(() -> {
            Cor cor = corDao.obterPorId(id);

            if (callback != null) {
                callback.onResult(cor);
            }
        });
    }

    // Obter todas as cores
    public void obterTodas(OnListaCoresCallback callback) {
        executorService.execute(() -> {
            List<Cor> lista = corDao.obterTodas();

            if (callback != null) {
                callback.onResult(lista);
            }
        });
    }

    // Eliminar cor
    public void eliminar(Cor cor, CorRepository.OnUpdateCallback callback) {
        executorService.execute(() -> {
            int resultado = corDao.eliminar(cor);

            if (callback != null) {
                callback.onResult(resultado);
            }
        });
    }

    public void eliminarPorIds(List<Integer> ids, CorRepository.OnUpdateCallback callback) {
        executorService.execute(() -> {
            int resultado = corDao.eliminarPorIds(ids);

            if (callback != null) {
                callback.onResult(resultado);
            }
        });
    }

    public void eliminarTodas(CorRepository.OnUpdateCallback callback) {
        DatabaseExecutor.getExecutor().execute(() -> {
            int n = corDao.eliminarTodas();
            if (callback != null) callback.onResult(n);
        });
    }

    public void obterRecentes(int limite, OnListaCoresCallback callback) {
        executorService.execute(() -> {
            List<Cor> lista = corDao.obterRecentes(limite);

            if (callback != null) {
                callback.onResult(lista);
            }
        });
    }

    /** SÍNCRONO: chamar apenas a partir do DatabaseExecutor, nunca da main thread. */
    public List<Cor> obterTodasSync() {
        return corDao.obterTodas();
    }

    // Callbacks

    public interface OnInsertCallback {
        void onResult(long id);
    }

    public interface OnUpdateCallback {
        void onResult(int resultado);
    }

    public interface OnCorCallback {
        void onResult(Cor cor);
    }

    public interface OnListaCoresCallback {
        void onResult(List<Cor> lista);
    }
}
