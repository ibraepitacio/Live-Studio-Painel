package br.com.livestudioept.painel;

import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Live Studio EPT Painel: o Reginaldo ve e controla as licencas do
 * Live Studio EPT Pro pelo celular (quem pagou, vencimento,
 * liberar 30 dias, bloquear/desbloquear, excluir teste).
 *
 * A senha do painel e digitada por ele e guardada SO neste aparelho
 * (SharedPreferences). Nunca fica no codigo nem no repositorio.
 * O servidor (Google Apps Script) confere a senha em toda chamada:
 * POST JSON {acao:"painel_usuarios", senha:"..."} e
 * {acao:"painel_acao", senha:"...", email:"...", comando:"liberar30|bloquear|desbloquear"}
 * e {acao:"painel_apagar", senha:"...", email:"..."} (excluir, com
 * confirmacao; o servidor nao apaga quem tem pagamento aprovado).
 */
public class MainActivity extends AppCompatActivity {

    // Servidor do Live Studio EPT Pro (Google Apps Script), o mesmo
    // do programa do computador e do aplicativo de controle.
    private static final String SERVIDOR_URL =
            "https://script.google.com/macros/s/AKfycbzM_sAKjP5M-GvDY7_Yf50U6u6wBJVCIyXgyAH3k16OakPR6sKzaq0fv7KgcoNxAMupKQ/exec";

    // Manifesto de atualizacao interna (mesmo padrao dos outros apps):
    // {"versao":"1.0.0","url":"https://.../LiveStudioEPTPainel.apk"}
    private static final String UPDATE_JSON_URL =
            "https://github.com/ibraepitacio/Live-Studio-Painel/releases/latest/download/update.json";

    private static final int COR_FUNDO = 0xFF10131A;
    private static final int COR_CARTAO = 0xFF171D29;
    private static final int COR_AZUL = 0xFF1F6FEB;
    private static final int COR_VERDE = 0xFF1A7F37;
    private static final int COR_VERMELHO = 0xFFB42318;
    private static final int COR_TEXTO = 0xFFEEEEEE;
    private static final int COR_TEXTO_FRACO = 0xFF9AA4B2;
    private static final int COR_OK = 0xFF3FB950;
    private static final int COR_ERRO = 0xFFF85149;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private TextView aviso;
    private EditText campoSenha;
    private EditText campoBusca;
    private LinearLayout listaUsuarios;
    private TextView resumo;
    private final List<JSONObject> usuarios = new ArrayList<>();
    private boolean atualizacaoVerificada = false;
    private String apkPendenteUrl; // atualizacao esperando a permissao de instalar
    private boolean atualizando = false;
    private boolean carregando = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("painel", MODE_PRIVATE);
        if (senhaSalva() != null) {
            mostrarPainel();
            carregarUsuarios();
        } else {
            mostrarSenha();
        }
        verificarAtualizacao();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltou da tela de permissao de instalar: se liberou, baixa e
        // instala direto, sem ele precisar tocar em mais nada.
        if (apkPendenteUrl != null && podeInstalar()) {
            String url = apkPendenteUrl;
            apkPendenteUrl = null;
            baixarEInstalar(url);
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private String versaoAtual() {
        try {
            String nome = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return nome == null ? "0.0.0" : nome;
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    // ---------- Tela da senha ----------

    private void mostrarSenha() {
        LinearLayout raiz = colunaBase();
        raiz.addView(titulo("Live Studio EPT Painel"));
        raiz.addView(subtitulo("Licenças do Live Studio EPT Pro.\n"
                + "Digite a senha do painel (a mesma do painel na internet). "
                + "Ela fica guardada só neste celular."));

        campoSenha = campo("Senha do painel",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        raiz.addView(campoSenha, margens(0, 18, 0, 0));

        Button entrar = botao("Entrar", COR_AZUL);
        entrar.setOnClickListener(v -> {
            String senha = campoSenha.getText().toString();
            if (senha.trim().isEmpty()) {
                mostrarAviso("Digite a senha do painel.", true);
                return;
            }
            // So guarda depois que o servidor aceita (ver carregarUsuarios).
            prefs.edit().putString("senha_tentativa", senha).apply();
            mostrarPainel();
            carregarUsuarios();
        });
        raiz.addView(entrar, margens(0, 14, 0, 0));

        aviso = textoAviso();
        raiz.addView(aviso, margens(0, 14, 0, 0));
        setContentView(rolagem(raiz));
    }

    // ---------- Tela do painel ----------

    private void mostrarPainel() {
        LinearLayout raiz = colunaBase();
        raiz.addView(titulo("Licenças do Pro"));
        resumo = subtitulo("Carregando usuários...");
        raiz.addView(resumo);

        campoBusca = campo("Buscar por nome ou e-mail", InputType.TYPE_CLASS_TEXT);
        campoBusca.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { desenharLista(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        raiz.addView(campoBusca, margens(0, 16, 0, 0));

        Button atualizar = botao("Atualizar lista", COR_AZUL);
        atualizar.setOnClickListener(v -> carregarUsuarios());
        raiz.addView(atualizar, margens(0, 10, 0, 0));

        aviso = textoAviso();
        raiz.addView(aviso, margens(0, 12, 0, 0));

        listaUsuarios = new LinearLayout(this);
        listaUsuarios.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(listaUsuarios, margens(0, 8, 0, 0));

        Button sair = botao("Sair (apagar a senha deste celular)", COR_CARTAO);
        sair.setTextColor(COR_TEXTO_FRACO);
        sair.setOnClickListener(v -> {
            prefs.edit().clear().apply();
            usuarios.clear();
            mostrarSenha();
        });
        raiz.addView(sair, margens(0, 28, 0, 0));

        setContentView(rolagem(raiz));
    }

    private void desenharLista() {
        if (listaUsuarios == null) return;
        listaUsuarios.removeAllViews();
        String busca = campoBusca == null ? ""
                : campoBusca.getText().toString().trim().toLowerCase(Locale.ROOT);
        long agora = System.currentTimeMillis();
        int liberados = 0, vencidos = 0, bloqueados = 0, mostrados = 0;
        for (JSONObject u : usuarios) {
            boolean bloqueado = u.optBoolean("bloqueado", false);
            long vence = lerData(u.optString("vence_em", ""));
            boolean liberado = !bloqueado && vence > agora;
            if (bloqueado) bloqueados++; else if (liberado) liberados++; else vencidos++;
        }
        if (resumo != null) {
            resumo.setText(usuarios.size() + " usuários  •  " + liberados + " liberados  •  "
                    + vencidos + " vencidos  •  " + bloqueados + " bloqueados");
        }
        for (JSONObject u : usuarios) {
            String nome = u.optString("nome", "").trim();
            String email = u.optString("email", "").trim();
            if (!busca.isEmpty()
                    && !nome.toLowerCase(Locale.ROOT).contains(busca)
                    && !email.toLowerCase(Locale.ROOT).contains(busca)) {
                continue;
            }
            mostrados++;
            listaUsuarios.addView(cartaoUsuario(u, agora), margens(0, 10, 0, 0));
        }
        if (mostrados == 0) {
            TextView vazio = subtitulo(usuarios.isEmpty()
                    ? "Nenhum usuário ainda."
                    : "Nenhum usuário com essa busca.");
            listaUsuarios.addView(vazio, margens(0, 10, 0, 0));
        }
    }

    private LinearLayout cartaoUsuario(JSONObject u, long agora) {
        String nome = u.optString("nome", "").trim();
        String email = u.optString("email", "").trim();
        boolean bloqueado = u.optBoolean("bloqueado", false);
        long vence = lerData(u.optString("vence_em", ""));
        boolean liberado = !bloqueado && vence > agora;

        LinearLayout cartao = new LinearLayout(this);
        cartao.setOrientation(LinearLayout.VERTICAL);
        cartao.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(COR_CARTAO);
        fundo.setCornerRadius(dp(14));
        fundo.setStroke(dp(1), 0xFF2A3345);
        cartao.setBackground(fundo);

        TextView nomeView = new TextView(this);
        nomeView.setText(nome.isEmpty() ? email : nome);
        nomeView.setTextColor(COR_TEXTO);
        nomeView.setTextSize(18);
        nomeView.setTypeface(Typeface.DEFAULT_BOLD);
        cartao.addView(nomeView);

        if (!nome.isEmpty()) {
            TextView emailView = new TextView(this);
            emailView.setText(email);
            emailView.setTextColor(COR_TEXTO_FRACO);
            emailView.setTextSize(15);
            cartao.addView(emailView);
        }

        String situacao = bloqueado ? "Bloqueado" : (liberado ? "Liberado" : "Vencido");
        TextView sitView = new TextView(this);
        sitView.setText(situacao + (vence > 0
                ? "  •  vence em " + new SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
                        .format(new Date(vence))
                : "  •  sem vencimento"));
        sitView.setTextColor(bloqueado || !liberado ? COR_ERRO : COR_OK);
        sitView.setTextSize(16);
        sitView.setPadding(0, dp(6), 0, 0);
        cartao.addView(sitView);

        LinearLayout fileira = new LinearLayout(this);
        fileira.setOrientation(LinearLayout.HORIZONTAL);

        Button liberar = botao("Liberar 30 dias", COR_VERDE);
        liberar.setTextSize(15);
        liberar.setOnClickListener(v -> confirmarAcao(email, "liberar30",
                "Liberar 30 dias para " + (nome.isEmpty() ? email : nome) + "?"));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, dp(12), dp(4), 0);
        fileira.addView(liberar, lp1);

        Button bloquear = botao(bloqueado ? "Desbloquear" : "Bloquear",
                bloqueado ? COR_AZUL : COR_VERMELHO);
        bloquear.setTextSize(15);
        bloquear.setOnClickListener(v -> confirmarAcao(email,
                bloqueado ? "desbloquear" : "bloquear",
                (bloqueado ? "Desbloquear " : "Bloquear ")
                        + (nome.isEmpty() ? email : nome) + "?"));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(dp(4), dp(12), 0, 0);
        fileira.addView(bloquear, lp2);

        cartao.addView(fileira);

        long criado = lerData(u.optString("criado_em", ""));
        boolean pagou = u.optBoolean("tem_pagamento_aprovado", false);
        TextView detalhe = new TextView(this);
        detalhe.setText((criado > 0
                ? "Cadastrado em " + new SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
                        .format(new Date(criado)) + "  •  "
                : "")
                + (pagou ? "Pagamento aprovado" : "Sem pagamento aprovado"));
        detalhe.setTextColor(COR_TEXTO_FRACO);
        detalhe.setTextSize(14);
        detalhe.setPadding(0, dp(8), 0, 0);
        cartao.addView(detalhe);

        Button excluir = botao("Excluir", COR_CARTAO);
        excluir.setTextColor(COR_ERRO);
        excluir.setTextSize(15);
        excluir.setOnClickListener(v -> confirmarExcluir(nome, email, pagou));
        cartao.addView(excluir, margens(0, 10, 0, 0));

        return cartao;
    }

    private void confirmarAcao(String email, String comando, String pergunta) {
        new AlertDialog.Builder(this)
                .setTitle("Confirmar")
                .setMessage(pergunta)
                .setPositiveButton("Sim", (dialogo, qual) -> enviarAcao(email, comando))
                .setNegativeButton("Não", null)
                .show();
    }

    private void confirmarExcluir(String nome, String email, boolean pagou) {
        String quem = (nome.isEmpty() ? email : nome + "\n" + email);
        String avisoTexto = pagou
                ? "Este usuário tem pagamento aprovado. O servidor não vai apagar cliente que pagou."
                : "Sem pagamento aprovado (parece teste).";
        new AlertDialog.Builder(this)
                .setTitle("Excluir usuário?")
                .setMessage(quem + "\n\n" + avisoTexto
                        + "\n\nApaga da lista de licenças e não tem volta. "
                        + "Confira se é mesmo um teste, e não um cliente.")
                .setPositiveButton("Excluir", (dialogo, qual) -> enviarExcluir(email))
                .setNegativeButton("Não", null)
                .show();
    }

    // ---------- Servidor ----------

    private String senhaParaUsar() {
        String tentativa = prefs.getString("senha_tentativa", null);
        if (tentativa != null && !tentativa.isEmpty()) return tentativa;
        return senhaSalva();
    }

    private void carregarUsuarios() {
        if (carregando) return;
        String senha = senhaParaUsar();
        if (senha == null) { mostrarSenha(); return; }
        carregando = true;
        mostrarAviso("Carregando...", false);
        executor.execute(() -> {
            try {
                JSONObject pedido = new JSONObject();
                pedido.put("acao", "painel_usuarios");
                pedido.put("senha", senha);
                JSONObject resposta = postJson(SERVIDOR_URL, pedido);
                runOnUiThread(() -> {
                    carregando = false;
                    tratarResposta(resposta, senha, "Lista atualizada ✔");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    carregando = false;
                    mostrarAviso("Sem resposta do servidor. Confira a internet e toque em Atualizar lista.", true);
                });
            }
        });
    }

    private void enviarAcao(String email, String comando) {
        String senha = senhaParaUsar();
        if (senha == null) { mostrarSenha(); return; }
        mostrarAviso("Enviando...", false);
        executor.execute(() -> {
            try {
                JSONObject pedido = new JSONObject();
                pedido.put("acao", "painel_acao");
                pedido.put("senha", senha);
                pedido.put("email", email);
                pedido.put("comando", comando);
                JSONObject resposta = postJson(SERVIDOR_URL, pedido);
                runOnUiThread(() -> tratarResposta(resposta, senha, "Feito ✔"));
            } catch (Exception e) {
                runOnUiThread(() -> mostrarAviso(
                        "Sem resposta do servidor. Confira a internet e tente de novo.", true));
            }
        });
    }

    private void enviarExcluir(String email) {
        String senha = senhaParaUsar();
        if (senha == null) { mostrarSenha(); return; }
        mostrarAviso("Excluindo...", false);
        executor.execute(() -> {
            try {
                JSONObject pedido = new JSONObject();
                pedido.put("acao", "painel_apagar");
                pedido.put("senha", senha);
                pedido.put("email", email);
                JSONObject resposta = postJson(SERVIDOR_URL, pedido);
                runOnUiThread(() -> tratarResposta(resposta, senha, "Excluído ✔"));
            } catch (Exception e) {
                runOnUiThread(() -> mostrarAviso(
                        "Sem resposta do servidor. Confira a internet e tente de novo.", true));
            }
        });
    }

    private void tratarResposta(JSONObject resposta, String senha, String sucesso) {
        if (resposta.optBoolean("ok", false)) {
            // Senha aceita pelo servidor: agora sim guarda neste aparelho.
            prefs.edit().putString("senha", senha).remove("senha_tentativa").apply();
            usuarios.clear();
            JSONArray lista = resposta.optJSONArray("usuarios");
            if (lista != null) {
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject u = lista.optJSONObject(i);
                    if (u != null) usuarios.add(u);
                }
            }
            desenharLista();
            mostrarAviso(sucesso, false);
        } else {
            String erro = resposta.optString("erro", "O servidor não aceitou.");
            if (erro.toLowerCase(Locale.ROOT).contains("senha")) {
                prefs.edit().remove("senha").remove("senha_tentativa").apply();
                mostrarSenha();
                mostrarAviso("Senha errada. Confira e tente de novo.", true);
            } else {
                mostrarAviso(erro, true);
            }
        }
    }

    /**
     * POST JSON no Apps Script. Ele responde 302 para outro endereco;
     * o redirecionamento e seguido na mao com GET, que e como o
     * Apps Script entrega a resposta.
     */
    private JSONObject postJson(String urlTexto, JSONObject corpo) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(urlTexto).openConnection();
        conexao.setConnectTimeout(10000);
        conexao.setReadTimeout(20000);
        conexao.setInstanceFollowRedirects(false);
        conexao.setRequestMethod("POST");
        conexao.setDoOutput(true);
        conexao.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conexao.setRequestProperty("Accept", "application/json");
        try (OutputStream saida = conexao.getOutputStream()) {
            saida.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
        }
        int status = conexao.getResponseCode();
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
            String destino = conexao.getHeaderField("Location");
            conexao.disconnect();
            if (destino == null || destino.isEmpty()) throw new Exception("Sem destino");
            return getJson(destino);
        }
        try {
            return lerJson(conexao, status);
        } finally {
            conexao.disconnect();
        }
    }

    private JSONObject getJson(String urlTexto) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(urlTexto).openConnection();
        conexao.setConnectTimeout(10000);
        conexao.setReadTimeout(20000);
        conexao.setInstanceFollowRedirects(true);
        conexao.setRequestProperty("Accept", "application/json");
        try {
            return lerJson(conexao, conexao.getResponseCode());
        } finally {
            conexao.disconnect();
        }
    }

    private JSONObject lerJson(HttpURLConnection conexao, int status) throws Exception {
        InputStream entrada = status >= 200 && status < 400
                ? conexao.getInputStream() : conexao.getErrorStream();
        StringBuilder corpo = new StringBuilder();
        if (entrada != null) {
            try (BufferedReader leitor = new BufferedReader(
                    new InputStreamReader(entrada, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = leitor.readLine()) != null) corpo.append(linha);
            }
        }
        return new JSONObject(corpo.toString());
    }

    private long lerData(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equals(iso.trim())) return 0;
        String[] formatos = {
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd"
        };
        for (String formato : formatos) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(formato, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date data = sdf.parse(iso.trim());
                if (data != null) return data.getTime();
            } catch (Exception ignorado) {
                // Tenta o proximo formato.
            }
        }
        return 0;
    }

    // ---------- Atualizacao interna ----------

    private boolean atividadeViva() {
        return !isFinishing() && !isDestroyed();
    }

    // Ao abrir, confere sozinho se saiu versao nova. Qualquer erro
    // (sem internet, manifesto ainda nao publicado) e silencioso:
    // o painel abre normal, sem aviso.
    private void verificarAtualizacao() {
        if (atualizacaoVerificada) return;
        atualizacaoVerificada = true;
        // Thread propria: nao espera a lista de usuarios carregar.
        new Thread(() -> {
            try {
                JSONObject manifesto = getJson(UPDATE_JSON_URL);
                String versaoNova = manifesto.optString("versao", "");
                String urlApk = manifesto.optString("url", "");
                if (!versaoNova.isEmpty() && urlApk.startsWith("https://")
                        && versaoMaior(versaoNova, versaoAtual())) {
                    runOnUiThread(() -> {
                        if (!atividadeViva()) return;
                        new AlertDialog.Builder(this)
                                .setTitle("Nova versão disponível")
                                .setMessage("Versão " + versaoNova
                                        + " do Live Studio EPT Painel.\n\n"
                                        + "Toque em Atualizar agora: o aplicativo "
                                        + "baixa e instala a versão nova por cima, "
                                        + "sem baixar arquivo solto e sem apagar "
                                        + "a senha guardada.")
                                .setPositiveButton("Atualizar agora",
                                        (dialogo, qual) -> atualizarDireto(urlApk))
                                .setNegativeButton("Depois", null)
                                .show();
                    });
                }
            } catch (Exception ignorado) {
                // Sem internet ou manifesto ainda nao publicado: segue normal.
            }
        }).start();
    }

    private boolean podeInstalar() {
        return Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls();
    }

    // Atualiza direto, dentro do app. Se o Android ainda nao liberou
    // este app para instalar, pede a permissao uma unica vez e, ao
    // voltar da tela de permissao, continua sozinho (onResume).
    private void atualizarDireto(String urlApk) {
        if (atualizando) return;
        if (!podeInstalar()) {
            apkPendenteUrl = urlApk;
            new AlertDialog.Builder(this)
                    .setTitle("Permissão para atualizar")
                    .setMessage("Para atualizar direto, o Android pede uma "
                            + "permissão uma única vez: permitir que o Live "
                            + "Studio EPT Painel instale aplicativos.\n\n"
                            + "Toque em Abrir permissão, ligue a chave e volte: "
                            + "a atualização continua sozinha.")
                    .setPositiveButton("Abrir permissão", (dialogo, qual) -> {
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            apkPendenteUrl = null;
                            erroAtualizacao(urlApk,
                                    "Não consegui abrir a tela de permissão.");
                        }
                    })
                    .setNegativeButton("Depois", (dialogo, qual) -> apkPendenteUrl = null)
                    .show();
            return;
        }
        baixarEInstalar(urlApk);
    }

    private void baixarEInstalar(String urlApk) {
        if (atualizando || !atividadeViva()) return;
        atualizando = true;
        ProgressDialog progresso = new ProgressDialog(this);
        progresso.setTitle("Atualizando o Painel");
        progresso.setMessage("Baixando a versão nova...");
        progresso.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progresso.setMax(100);
        progresso.setCancelable(false);
        progresso.show();
        new Thread(() -> {
            try {
                File pasta = new File(getCacheDir(), "atualizacao");
                if (!pasta.exists()) pasta.mkdirs();
                File parcial = new File(pasta, "LiveStudioEPTPainel.apk.parcial");
                File destino = new File(pasta, "LiveStudioEPTPainel.apk");
                HttpURLConnection conexao = abrirSeguindo(urlApk);
                long total = conexao.getContentLengthLong();
                long baixado = 0;
                int ultimoPct = -1;
                try (InputStream entrada = conexao.getInputStream();
                     FileOutputStream saida = new FileOutputStream(parcial)) {
                    byte[] buffer = new byte[16384];
                    int lidos;
                    while ((lidos = entrada.read(buffer)) > 0) {
                        saida.write(buffer, 0, lidos);
                        baixado += lidos;
                        if (total > 0) {
                            int pct = (int) (baixado * 100 / total);
                            if (pct != ultimoPct) {
                                ultimoPct = pct;
                                final int p = pct;
                                final String mb = String.format(Locale.US,
                                        "Baixando a versão nova... %.1f de %.1f MB",
                                        baixado / 1048576.0, total / 1048576.0);
                                runOnUiThread(() -> {
                                    progresso.setProgress(p);
                                    progresso.setMessage(mb);
                                });
                            }
                        }
                    }
                } finally {
                    conexao.disconnect();
                }
                if (baixado < 100000) throw new Exception("download incompleto");
                if (destino.exists()) destino.delete();
                if (!parcial.renameTo(destino)) {
                    throw new Exception("nao consegui guardar o arquivo");
                }
                conferirApkBaixado(destino);
                runOnUiThread(() -> {
                    atualizando = false;
                    fecharProgresso(progresso);
                    if (atividadeViva()) instalarApk(destino, urlApk);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    atualizando = false;
                    fecharProgresso(progresso);
                    if (atividadeViva()) {
                        erroAtualizacao(urlApk, "Não consegui baixar a atualização. "
                                + "Confira a internet e tente de novo.");
                    }
                });
            }
        }).start();
    }

    private void fecharProgresso(ProgressDialog progresso) {
        try {
            if (progresso.isShowing()) progresso.dismiss();
        } catch (Exception ignorado) {
            // Tela ja fechou: nada a fazer.
        }
    }

    // So instala se o arquivo baixado for mesmo este aplicativo e
    // uma versao mais nova que a instalada.
    private void conferirApkBaixado(File apk) throws Exception {
        PackageInfo info = getPackageManager()
                .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        if (info == null || !getPackageName().equals(info.packageName)) {
            throw new Exception("arquivo nao e o Painel");
        }
        long codigoNovo = Build.VERSION.SDK_INT >= 28
                ? info.getLongVersionCode() : info.versionCode;
        PackageInfo instalado = getPackageManager().getPackageInfo(getPackageName(), 0);
        long codigoAtual = Build.VERSION.SDK_INT >= 28
                ? instalado.getLongVersionCode() : instalado.versionCode;
        if (codigoNovo <= codigoAtual) throw new Exception("versao nao e mais nova");
    }

    // O GitHub redireciona o download da release; seguimos ate o arquivo.
    private HttpURLConnection abrirSeguindo(String url) throws Exception {
        String atual = url;
        for (int i = 0; i < 6; i++) {
            if (!atual.startsWith("https://")) {
                throw new Exception("endereco nao seguro");
            }
            HttpURLConnection conexao = (HttpURLConnection) new URL(atual).openConnection();
            conexao.setConnectTimeout(20000);
            conexao.setReadTimeout(60000);
            conexao.setInstanceFollowRedirects(false);
            conexao.setRequestProperty("User-Agent", "LiveStudioEPTPainel-Android");
            int codigo = conexao.getResponseCode();
            if (codigo == 301 || codigo == 302 || codigo == 303
                    || codigo == 307 || codigo == 308) {
                String destino = conexao.getHeaderField("Location");
                conexao.disconnect();
                if (destino == null) throw new Exception("redirecionamento sem destino");
                atual = new URL(new URL(atual), destino).toString();
                continue;
            }
            if (codigo != 200) throw new Exception("servidor respondeu " + codigo);
            return conexao;
        }
        throw new Exception("redirecionamentos demais");
    }

    // Abre a instalacao do Android por cima da versao atual: so a
    // confirmacao do sistema, sem navegador e sem arquivo solto.
    private void instalarApk(File apk, String urlApk) {
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            erroAtualizacao(urlApk, "Baixei a versão nova, mas não consegui "
                    + "abrir a instalação.");
        }
    }

    private void erroAtualizacao(String urlApk, String mensagem) {
        if (!atividadeViva()) return;
        new AlertDialog.Builder(this)
                .setTitle("Atualização")
                .setMessage(mensagem)
                .setPositiveButton("Tentar de novo",
                        (dialogo, qual) -> atualizarDireto(urlApk))
                .setNegativeButton("Depois", null)
                .show();
    }

    static boolean versaoMaior(String nova, String atual) {
        String[] a = nova.trim().split("\\.");
        String[] b = atual.trim().split("\\.");
        int total = Math.max(a.length, b.length);
        for (int i = 0; i < total; i++) {
            int na = i < a.length ? numeroOuZero(a[i]) : 0;
            int nb = i < b.length ? numeroOuZero(b[i]) : 0;
            if (na != nb) return na > nb;
        }
        return false;
    }

    private static int numeroOuZero(String texto) {
        try {
            return Integer.parseInt(texto.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------- Senha guardada ----------

    private String senhaSalva() {
        String senha = prefs.getString("senha", null);
        return senha == null || senha.isEmpty() ? null : senha;
    }

    // ---------- Pecas da tela (visual escuro igual ao controle) ----------

    private LinearLayout colunaBase() {
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(COR_FUNDO);
        raiz.setPadding(dp(20), dp(28), dp(20), dp(28));
        return raiz;
    }

    private ScrollView rolagem(LinearLayout raiz) {
        ScrollView rolagem = new ScrollView(this);
        rolagem.setBackgroundColor(COR_FUNDO);
        rolagem.setFillViewport(true);
        rolagem.addView(raiz, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return rolagem;
    }

    private TextView titulo(String texto) {
        TextView t = new TextView(this);
        t.setText(texto);
        t.setTextColor(COR_TEXTO);
        t.setTextSize(24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView subtitulo(String texto) {
        TextView t = new TextView(this);
        t.setText(texto);
        t.setTextColor(COR_TEXTO_FRACO);
        t.setTextSize(15);
        t.setPadding(0, dp(8), 0, 0);
        return t;
    }

    private TextView textoAviso() {
        TextView t = new TextView(this);
        t.setTextColor(COR_TEXTO);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void mostrarAviso(String texto, boolean erro) {
        if (aviso == null) return;
        aviso.setText(texto);
        aviso.setTextColor(erro ? COR_ERRO : COR_OK);
    }

    private Button botao(String texto, int cor) {
        Button b = new Button(this);
        b.setText(texto);
        b.setTextColor(Color.WHITE);
        b.setTextSize(17);
        b.setAllCaps(false);
        b.setPadding(dp(12), dp(14), dp(12), dp(14));
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(cor);
        fundo.setCornerRadius(dp(12));
        b.setBackground(fundo);
        return b;
    }

    private EditText campo(String dica, int tipo) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setHintTextColor(COR_TEXTO_FRACO);
        e.setTextColor(COR_TEXTO);
        e.setTextSize(17);
        e.setInputType(tipo);
        e.setSingleLine(true);
        e.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(COR_CARTAO);
        fundo.setCornerRadius(dp(12));
        fundo.setStroke(dp(1), 0xFF2A3345);
        e.setBackground(fundo);
        return e;
    }

    private LinearLayout.LayoutParams margens(int esquerda, int topo, int direita, int baixo) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(esquerda), dp(topo), dp(direita), dp(baixo));
        return lp;
    }

    private int dp(int valor) {
        return Math.round(valor * getResources().getDisplayMetrics().density);
    }
}
