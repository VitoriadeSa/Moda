# Moda de Bolsa

##  Descrição

Moda de Bolsa é uma aplicação Android desenvolvida no âmbito da unidade curricular de Programação de Dispositivos Móveis da Universidade da Beira Interior. A aplicação disponibiliza um pequeno leque de moldes, tecidos e cores e permite gerir projetos de costura, incluindo equipas, tarefas, moldes, tecidos, cores, datas de entrega e colaboração entre utilizadores. A aplicação segue a regra *offline-first*, pelo que após o início de sessão, pode ser usada normalmente de forma *offline*.

---

##  Requisitos

- Android Studio Quail Feature Drop 2025.1.3 ou superior
- JDK 17 (ou versão compatível com o Android Studio utilizado)
- Gradle incluído no projeto
- Ligação à Internet para autenticação e sincronização com a Supabase

###  Requisitos Android

- **SDK mínimo:** Android 10 (API 29)
- **SDK alvo:** Android 16 (API 37)

---

##  Obter o Projeto

###  Opção 1 - Clonar o Repositório

```
git clone <https://github.com/VitoriadeSa/Moda>
```

Abrir posteriormente a pasta do projeto no Android Studio.

###  Opção 2 - Importar Arquivo ZIP

1. Descarregar o ficheiro ZIP do projeto.
2. Extrair o conteúdo para uma pasta local.

---

##  Abrir o Projeto

1. Iniciar o Android Studio.
2. Selecionar **Open an Existing Project**.
3. Escolher a pasta do projeto.
4. Aguardar pela sincronização automática do Gradle.
5. Confirmar a instalação de eventuais SDKs ou dependências solicitadas pelo Android Studio.

---

##  Executar a Aplicação

###  Em Emulador Android

1. Abrir o **Device Manager**.
2. Criar ou selecionar um dispositivo virtual.
3. Recomenda-se um dos seguintes perfis:
   - Medium Phone (API 31 ou superior)
   - Medium Tablet (API 33 ou superior)
   - Pixel 10 Pro XL
4. Iniciar o emulador.
5. Selecionar o dispositivo na barra superior do Android Studio.
6. Premir **Run** (▶).

###  Em Dispositivo Físico

1. Ativar as **Opções de Programador**.
2. Ativar a **Depuração USB**.
3. Ligar o dispositivo ao computador.
4. Autorizar a depuração quando solicitado.
5. Selecionar o dispositivo no Android Studio.
6. Premir **Run** (▶).

---

##  Funcionalidades Principais

- Autenticação de utilizadores.
- Disponibilização *offline* de moldes, tecidos e cores.
- Gestão de equipas.
- Gestão de projetos de equipa: associação de moldes, tecidos e cores, gestão de tarefas e definição de datas de entrega.
- Notificações com lembretes da aproximação da data de entrega.
- Funcionamento offline com Room.
- Sincronização remota com Supabase.

---

##  Notas

- A aplicação pode ser utilizada sem ligação à Internet para a maioria das operações.
- A sincronização com a Supabase é realizada automaticamente quando existe conexão à rede.
- As notificações requerem autorização do utilizador em dispositivos com Android 13 ou superior.
- O uso da aplicação depende da autenticação inicial. Após ser feita uma vez, a app pode ser usada sem necessidade de passar pelo processo de início de sessão.

---

---

##  Limitações atuais da aplicação

- Eliminar membro não é refletido para o membro que é eliminado. Ou seja, eliminar equipa não retira a associação do membro que a eliminou a ela: o e-mail não desaparece na equipa.
- Os itens de progresso num projeto não são eliminados para todos, mas apenas localmente para o utilizador que eliminou.

---

##  Autoras

Projeto desenvolvido no âmbito da unidade curricular de Programação de Dispositivos Móveis (2026/2027), pelas alunas Bernardete Coelho, Inês Menezes e Vitória Sá, na Universidade da Beira Interior. O projeto foi orientado pelo Prof. Dr. Paulo Fazendeiro.
