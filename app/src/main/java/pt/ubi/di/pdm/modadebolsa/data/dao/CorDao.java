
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

    @Query("DELETE FROM Cor WHERE idCor IN (:ids)")
    int eliminarPorIds(List<Integer> ids);
    @Query("DELETE FROM Cor")
    int eliminarTodas();

    @Query("SELECT * FROM Cor ORDER BY nome ASC")
    List<Cor> obterTodas();

    @Query("SELECT * FROM Cor ORDER BY idCor DESC LIMIT :limite")
    List<Cor> obterRecentes(int limite);

}
/*
É possível fazer isto
List<Cor> resultados = corDao.filtrar("Inverno", null);
 */