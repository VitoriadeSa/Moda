
package pt.ubi.di.pdm.modadebolsa.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.Item;

@Dao
public interface CorDao {

    @Insert
    long inserir(Cor cor);

    @Update
    int atualizar(Cor cor);

    @Query("SELECT * FROM Cor WHERE codigoHex = :codigoHex LIMIT 1")
    Cor obterPorHex(String codigoHex);

    @Query("SELECT * FROM Cor WHERE idCor = :id LIMIT 1")
    Cor obterPorId(int id);

    @Delete
    int eliminar(Cor cor);

    @Query("SELECT * FROM Cor ORDER BY nome ASC")
    List<Cor> obterTodas();

    @Query("SELECT * FROM Cor " +
            "WHERE favorito = 1 ORDER BY nome ASC")
    List<Cor> obterFavoritos();

    @Query("UPDATE Cor SET favorito = :favorito " +
            "WHERE idCor = :idCor")
    int atualizarFavorito(int idCor, boolean favorito);

    @Query("SELECT * FROM Cor ORDER BY idCor DESC LIMIT :limite")
    List<Cor> obterRecentes(int limite);

}
/*
É possível fazer isto
List<Cor> resultados = corDao.filtrar("Inverno", null);
 */