package pt.ubi.di.pdm.modadebolsa;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pt.ubi.di.pdm.modadebolsa.data.AppDatabase;
import pt.ubi.di.pdm.modadebolsa.data.CategoriaMolde;
import pt.ubi.di.pdm.modadebolsa.data.Cor;
import pt.ubi.di.pdm.modadebolsa.data.Molde;
import pt.ubi.di.pdm.modadebolsa.data.Tecido;
import pt.ubi.di.pdm.modadebolsa.data.repository.CorRepository;
import pt.ubi.di.pdm.modadebolsa.databinding.ActivityMainBinding;
import pt.ubi.di.pdm.modadebolsa.ui.NavegacaoInferior;
import pt.ubi.di.pdm.modadebolsa.ui.RecenteAdapter;
import pt.ubi.di.pdm.modadebolsa.ui.RecentesStore;
import pt.ubi.di.pdm.modadebolsa.ui.Silhuetas;

/** Dashboard inicial: moldes, tecidos e paletas usados mais recentemente. */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_PALETAS = "ModaDeBolsa_Paletas";
    private static final String KEY_PALETAS = "paletas_salvas";
    private static final int MAX_PALETAS = 3;

    private static final int MAX_CORES = 3;
    private CorRepository corRepository;

    private ActivityMainBinding binding;
    private RecenteAdapter adapterMoldes;
    private RecenteAdapter adapterTecidos;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        SupabaseAuth supabaseAuth = new SupabaseAuth(this);
        if (!supabaseAuth.isLoggedIn()) {
            Intent intent = new Intent(this, LoginActivity.class);
            startActivity(intent);
            finish();
            return;
        }

        // 0 = nenhum separador marcado: o dashboard não é um dos três separadores
        NavegacaoInferior.configurar(this, binding.bottomNav, 0);

        corRepository = new CorRepository(AppDatabase.getInstance(this).corDao());

        adapterMoldes = new RecenteAdapter(false, item -> {
            Intent i = new Intent(this, MoldeActivity.class);
            i.putExtra(MoldeActivity.EXTRA_ID_MOLDE, item.id);
            abrir(i);
        });
        binding.rvMoldesRecentes.setAdapter(adapterMoldes);

        adapterTecidos = new RecenteAdapter(true, item -> {
            Intent i = new Intent(this, TecidoActivity.class);
            i.putExtra(TecidoActivity.EXTRA_ID_TECIDO, item.id);
            abrir(i);
        });
        binding.rvTecidosRecentes.setAdapter(adapterTecidos);
    }

    /** Recarrega sempre que se volta ao dashboard, para refletir o que foi aberto/guardado entretanto. */
    @Override
    protected void onResume() {
        super.onResume();
        carregarRecentes();
        corRepository.obterRecentes(MAX_CORES, cores -> naUi(() -> mostrarCores(cores)));
    }

    private void abrir(Intent i) {
        startActivity(i);
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    // ------------------------------------------------------------------
    // Moldes e tecidos recentes (ids em SharedPreferences, dados na BD)
    // ------------------------------------------------------------------

    private void carregarRecentes() {
        List<Integer> idsMoldes = RecentesStore.obter(this, RecentesStore.MOLDES);
        List<Integer> idsTecidos = RecentesStore.obter(this, RecentesStore.TECIDOS);

        executor.execute(() -> {
            AppDatabase db = AppDatabase.getInstance(this);

            List<RecenteAdapter.Item> moldes = new ArrayList<>();
            for (int id : idsMoldes) {
                Molde m = db.moldeDao().obterPorId(id);
                if (m == null) continue;   // ex.: a BD foi recriada
                CategoriaMolde cat = db.categoriaMoldeDao().obterPorId(m.idCategoria);
                moldes.add(new RecenteAdapter.Item(m.idMolde, m.nomeMolde, m.pathImagem,
                        Silhuetas.paraCategoria(cat != null ? cat.nomeCategoria : null)));
            }

            List<RecenteAdapter.Item> tecidos = new ArrayList<>();
            for (int id : idsTecidos) {
                Tecido t = db.tecidoDao().obterPorId(id);
                if (t == null) continue;
                tecidos.add(new RecenteAdapter.Item(t.idTecido, t.nome, t.pathImagem,
                        R.drawable.bg_placeholder_tecido));
            }

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                adapterMoldes.definir(moldes);
                adapterTecidos.definir(tecidos);
                binding.tvMoldesVazio.setVisibility(moldes.isEmpty() ? View.VISIBLE : View.GONE);
                binding.tvTecidosVazio.setVisibility(tecidos.isEmpty() ? View.VISIBLE : View.GONE);
                binding.rvMoldesRecentes.setVisibility(moldes.isEmpty() ? View.GONE : View.VISIBLE);
                binding.rvTecidosRecentes.setVisibility(tecidos.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }

    /** Mostra as cores guardadas mais recentemente: "● #RRGGBB    ● #RRGGBB    ● #RRGGBB" */
    private void mostrarCores(List<Cor> cores) {
        if (cores == null || cores.isEmpty()) {
            binding.tvPaletaRecente.setText(R.string.home_sem_paletas);
            return;
        }

        SpannableStringBuilder texto = new SpannableStringBuilder();
        for (Cor cor : cores) {
            if (texto.length() > 0) texto.append("    ");
            adicionarCor(texto, cor.codigoHex);
        }
        binding.tvPaletaRecente.setText(texto);
    }

    /** Acrescenta "● #RRGGBB", com o círculo pintado da cor. */
    private void adicionarCor(SpannableStringBuilder sb, String hex) {
        int cor;
        try {
            cor = Color.parseColor(hex);
        } catch (IllegalArgumentException | NullPointerException e) {
            cor = Color.GRAY; // hex inválido: círculo cinzento
        }

        Drawable base = ContextCompat.getDrawable(this, R.drawable.ic_paleta_circulo);
        int inicio = sb.length();
        sb.append("  ").append(hex);   // os dois espaços são substituídos pelo círculo
        if (base == null) return;

        Drawable circulo = DrawableCompat.wrap(base.mutate());
        DrawableCompat.setTint(circulo, cor);
        circulo.setBounds(0, 0, base.getIntrinsicWidth(), base.getIntrinsicHeight());
        sb.setSpan(new ImageSpan(circulo, ImageSpan.ALIGN_BASELINE),
                inicio, inicio + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // Os callbacks dos repositories correm em thread de fundo
    private void naUi(Runnable acao) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(acao);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }
}
