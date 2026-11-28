package pt.ubi.di.pdm.modadebolsa;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.chip.ChipGroup;

import java.util.List;

import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.ValoresMolde;
import pt.ubi.di.pdm.modadebolsa.data.repository.MoldeRepository;
import pt.ubi.di.pdm.modadebolsa.data.repository.RepositoryProvider;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityListaMoldesBinding;
import pt.ubi.di.pdm.modadebolsa.ui.ChipsFiltro;
import pt.ubi.di.pdm.modadebolsa.ui.MoldeAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;
import pt.ubi.di.pdm.modadebolsa.ui.Silhuetas;

/** Moldes de uma categoria, com pesquisa por nome e filtro por dificuldade. */
public class ListaMoldesActivity extends AppCompatActivity {

    public static final String EXTRA_ID_CATEGORIA = "idCategoria";
    public static final String EXTRA_NOME_CATEGORIA = "nomeCategoria";

    private static final int COR_FILTRO_ATIVO = 0xFF9B78C0;
    private static final int COR_FILTRO_INATIVO = 0xFF757575;

    private ActivityListaMoldesBinding binding;
    private MoldeRepository repositorio;
    private MoldeAdapter adapter;
    private ChipGroup cgDificuldade;
    private OnBackPressedCallback fecharPainelAoVoltar;
    private int idCategoria;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityListaMoldesBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        findViewById(R.id.ivLogoTop).setOnClickListener(v -> {
            Intent intent = new Intent(this, HomeActivity.class); // swap to MainActivity.class if HomeActivity doesn't exist
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            finish();
        });

        NavegacaoInferior.configurar(this, binding.bottomNav, R.id.nav_moldes);

        idCategoria = getIntent().getIntExtra(EXTRA_ID_CATEGORIA, -1);
        String nomeCategoria = getIntent().getStringExtra(EXTRA_NOME_CATEGORIA);
        binding.tvTitulo.setText(getString(R.string.moldes_de,
                nomeCategoria != null ? nomeCategoria : ""));

        repositorio = new RepositoryProvider(this).getMoldeRepository();

        adapter = new MoldeAdapter(molde -> {
            Intent i = new Intent(this, MoldeActivity.class);
            i.putExtra(MoldeActivity.EXTRA_ID_MOLDE, molde.idMolde);
            startActivity(i);
            overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
        }, Silhuetas.paraCategoria(nomeCategoria));
        binding.rvMoldes.setAdapter(adapter);

        fecharPainelAoVoltar = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                definirPainelVisivel(false);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, fecharPainelAoVoltar);

        cgDificuldade = ChipsFiltro.adicionarGrupo(this, binding.llFiltros,
                R.string.molde_dificuldade, ValoresMolde.DIFICULDADES);

        configurarPesquisa();
        aplicarFiltros();   // primeira carga: sem filtro devolve todos os moldes da categoria
    }

    private void configurarPesquisa() {
        binding.searchBar.etPesquisa.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                adapter.filtrar(s.toString());
                atualizarEstadoVazio();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        binding.searchBar.etPesquisa.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                esconderTeclado();
                return true;
            }
            return false;
        });

        binding.searchBar.btnFiltros.setOnClickListener(v ->
                definirPainelVisivel(binding.painelFiltros.getVisibility() != View.VISIBLE));

        binding.btnPesquisar.setOnClickListener(v -> {
            aplicarFiltros();
            definirPainelVisivel(false);
        });

        binding.btnLimpar.setOnClickListener(v -> {
            cgDificuldade.clearCheck();
            aplicarFiltros();
            definirPainelVisivel(false);
        });
    }

    private void aplicarFiltros() {
        String dificuldade = ChipsFiltro.selecionado(cgDificuldade);

        ImageViewCompat.setImageTintList(binding.searchBar.btnFiltros,
                ColorStateList.valueOf(dificuldade != null ? COR_FILTRO_ATIVO : COR_FILTRO_INATIVO));

        repositorio.filtrar(idCategoria, dificuldade,
                lista -> runOnUiThread(() -> mostrar(lista)));
    }

    private void mostrar(List<Molde> lista) {
        if (isFinishing() || isDestroyed()) return;
        adapter.definirLista(lista);
        atualizarEstadoVazio();
    }

    private void atualizarEstadoVazio() {
        binding.tvVazio.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void definirPainelVisivel(boolean visivel) {
        binding.painelFiltros.setVisibility(visivel ? View.VISIBLE : View.GONE);
        fecharPainelAoVoltar.setEnabled(visivel);
        if (visivel) esconderTeclado();
    }

    private void esconderTeclado() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.getRoot().getWindowToken(), 0);
        }
        binding.searchBar.etPesquisa.clearFocus();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
