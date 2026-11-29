package pt.ubi.di.pdm.modadebolsa.data;

// Resultado de uma query (não é uma tabela): um projeto com o nome da sua equipa.
// Os nomes dos campos têm de coincidir com os aliases da query no ProjetoDao.
public class ProjetoComEquipa {

    public int idProjeto;
    public String nomeProjeto;
    public String nomeEquipa;

    // Texto mostrado na lista: "Conjunto de Festa - Equipa 1"
    public String rotulo() {
        return nomeProjeto + " - " + nomeEquipa;
    }
}