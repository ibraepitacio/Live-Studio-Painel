# Live Studio EPT Painel (Android)

Aplicativo do Reginaldo para ver e controlar as licenças do
**Live Studio EPT Pro** pelo celular: quem usa, situação
(Liberado/Vencido/Bloqueado), vencimento, **Liberar 30 dias**,
**Bloquear/Desbloquear**, **Excluir** (com confirmação; servidor não apaga quem tem pagamento aprovado), busca por nome/e-mail e atualizar lista.

- Pacote: `br.com.livestudioept.painel`, Java puro, visual escuro
  igual ao aplicativo de controle.
- A senha do painel é digitada no aplicativo e guardada **só no
  aparelho** (depois que o servidor aceita). Nunca fica no código.
- Servidor: Google Apps Script do Pro (`live-studio-pro-servidor`),
  rotas JSON por POST exigindo a senha:
  - `{acao:"painel_usuarios", senha}` → `{ok:true, usuarios:[...]}`
  - `{acao:"painel_acao", senha, email, comando:"liberar30|bloquear|desbloquear"}`
    → `{ok:true, usuarios:[...]}` (lista já atualizada)
  - `{acao:"painel_apagar", senha, email}` → apaga um usuário sem
    pagamento aprovado (teste) e devolve `{ok:true, usuarios:[...]}`;
    com pagamento aprovado → `{ok:false, erro:"Este usuario tem
    pagamento aprovado e nao foi apagado."}`. A lista traz também
    `criado_em`, `ultimo_pagamento` e `tem_pagamento_aprovado` para
    identificar teste x cliente.
  - Senha errada → `{ok:false, erro:"Senha errada"}`.
- Atualização interna: o aplicativo confere
  `https://github.com/ibraepitacio/Live-Studio-Painel/releases/latest/download/update.json`
  ao abrir e oferece baixar a versão nova.
- Assinatura fixa em `app/painel.p12` (alias `painel`): **não trocar
  nem apagar**, senão o Android recusa atualizar por cima.

## Publicar

1. Repositório `ibraepitacio/Live-Studio-Painel` com este código
   (o workflow `.github/workflows/publicar.yml` já vai junto).
2. Antes, implantar o servidor com as rotas novas (mesma URL).
3. Rodar o workflow com a tag da versão (ex.: `v1.0.1`, versão fixa no `app/build.gradle`): ele compila
   com Gradle 8.9 + JDK 17 e publica a release com
   `LiveStudioEPTPainel.apk` + `update.json`.
