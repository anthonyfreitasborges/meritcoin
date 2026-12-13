# Lab05S01 – Histórico e reversão de operações (funcionalidade 2.6)

**Sistema:** MeritCoin – Sistema de Moeda Estudantil (Release 3)
**Funcionalidade escolhida:** 2.6 – Histórico e reversão de operações

---

## 1. Problema de projeto identificado

Antes desta release, o envio de moedas (professor → aluno) e o resgate de vantagens (aluno → empresa) eram executados **direto** nos métodos do controller. O único registro do que acontecia eram os lançamentos em `Movement` (extrato). Isso trazia quatro problemas:

1. **Não existia um objeto que representasse a ação pedida.** O pedido e a execução aconteciam juntos, então não dava para deixar uma operação "esperando" e executá-la depois.
2. **Não dava para cancelar** algo que ainda não tinha acontecido, porque não havia estado intermediário.
3. **Não dava para estornar sem apagar.** Desfazer um envio exigiria remover ou editar lançamentos, perdendo o histórico financeiro.
4. **A lógica dependia de quem chamava.** Cada rota (envio, resgate) tinha seu próprio fluxo, sem um ponto único para registrar, consultar e administrar.

> **Desafio do enunciado:** como encapsular as operações de negócio de maneira que possam ser registradas, executadas e administradas independentemente de quem as solicita?

**Solução adotada:** cada envio ou resgate vira um objeto `BusinessOperation` persistido (tabela `operacoes`), com tipo, solicitante, origem, destino, vantagem, valor, datas e estado (`PENDENTE`, `EFETIVADA`, `CANCELADA`). A execução é feita por um comando escolhido pelo tipo da operação (`OperationCommand`). O estorno cria **outra** operação (`ESTORNO_ENVIO` / `ESTORNO_RESGATE`) ligada à original pelos campos `operacaoOriginal` e `estorno`, com lançamentos de valor oposto. Nada é apagado.

---

## 2. Responsabilidades envolvidas

| Participante | Responsabilidade |
|---|---|
| **Professor** | Solicita envio de moedas (imediato ou pendente); executa ou cancela as próprias operações pendentes; consulta suas operações. |
| **Aluno** | Solicita resgate de vantagem (imediato ou pendente); executa ou cancela os próprios resgates pendentes; consulta suas operações. |
| **Empresa parceira** | Confirma o uso do cupom (`UTILIZADO`). Depois disso, o resgate não pode mais ser estornado. |
| **Administrador** | Consulta **todas** as operações e executa o estorno administrativo quando as regras permitem. |
| `ApiController` | Recebe os eventos do sistema (criar, executar, cancelar, estornar, listar), verifica permissões e coordena a transação. |
| `BusinessOperation` | Guarda os dados da operação, o estado e o vínculo entre a operação original e o seu estorno. |
| `OperationCommand` | Executa a regra de cada tipo: `executeTransfer` (ENVIO) e `executeRedemption` (RESGATE). |
| `Movement` | Lançamento financeiro do extrato. Só é criado, nunca alterado ou apagado; o estorno gera novos lançamentos opostos. |
| `Redemption` | Cupom do resgate e seu estado (`GERADO`, `UTILIZADO`, `CANCELADO`). |
| `AuthService` | Garante que só o próprio solicitante executa/cancela e que só o administrador estorna. |
| `MailService` | Avisa aluno e empresa quando a operação é efetivada. |

---

## 3. Padrões GRASP utilizados e justificativa

### 3.1 Controller
**Onde:** `ApiController` recebe os eventos `POST /operacoes`, `POST /operacoes/{id}/executar`, `POST /operacoes/{id}/cancelar`, `POST /admin/operacoes/{id}/estornar` e `GET /operacoes`.
**Por quê:** a interface (React) não deve conter regra de negócio. Um controlador único recebe os eventos, valida a permissão e delega. O front só chama a rota e mostra o resultado, então qualquer tela (ou outro cliente) pode pedir a mesma operação.
**Observação:** hoje o `ApiController` concentra muitas responsabilidades (controller "inchado"). Como evolução, a lógica de operações pode ser movida para um `OperationService`, mantendo o controller só como porta de entrada.

### 3.2 Creator
**Onde:**
- O `ApiController` cria a `BusinessOperation` porque tem os dados de inicialização (professor, aluno, vantagem, quantidade, mensagem) vindos da requisição.
- A operação de estorno é criada **a partir da operação original**, copiando origem, destino, vantagem, resgate e quantidade, e apontando `operacaoOriginal` para ela.
- Os `Movement` e o `Redemption` são criados durante a execução do comando da operação e guardam a referência `operacao`, porque a operação é quem "registra" esses lançamentos.

**Por quê:** quem tem os dados necessários para criar o objeto é quem deve criá-lo. Isso deixa claro de onde vem cada lançamento e permite rastrear "qual operação gerou este movimento".

### 3.3 Information Expert (Especialista na Informação)
**Onde:** `BusinessOperation` é quem conhece `status`, `estorno` e `operacaoOriginal`. Por isso é a especialista para responder "pode ser cancelada?" (status `PENDENTE`) e "pode ser estornada?" (status `EFETIVADA` e `estorno == null`). `Redemption` é a especialista no estado do cupom (`GERADO` permite estorno), e o extrato de `Movement` é o especialista no saldo.
**Por quê:** a regra fica junto da informação que ela usa, evitando que várias partes do código precisem conhecer os campos internos da operação.
**Observação:** no código atual essas verificações estão escritas no controller; mover para métodos como `podeCancelar()` e `podeEstornar()` dentro de `BusinessOperation` aplicaria o padrão de forma completa.

### 3.4 Polymorphism (Polimorfismo) + Protected Variations (Variações Protegidas)
**Onde:** a interface funcional `OperationCommand` e o mapa `ENVIO → executeTransfer`, `RESGATE → executeRedemption` no método `execute`.
**Por quê:** em vez de um `if/else` ou `switch` crescente por tipo, cada tipo de operação tem seu próprio comportamento atrás da mesma interface. Para um novo tipo de operação, basta registrar um novo comando; o fluxo de criar → executar → cancelar → estornar não muda. Esse é o ponto de variação protegido. (No catálogo GoF, essa ideia corresponde ao padrão **Command**: a ação vira um objeto que pode ser guardado, executado depois e administrado.)

### 3.5 Indirection (Indireção)
**Onde:** a `BusinessOperation` fica **entre** quem solicita (professor/aluno pela interface) e quem executa (comando no servidor).
**Por quê:** é essa indireção que permite deixar a operação pendente, executá-la depois, cancelá-la ou estorná-la sem que o solicitante precise saber como a execução funciona. Resolve diretamente o desafio "independentemente de quem as solicita".

### 3.6 Pure Fabrication (Invenção Pura)
**Onde:** `OperationCommand`, `BusinessOperationRepository` e `AuthService` não são conceitos do domínio "moeda estudantil"; foram criados para organizar o software.
**Por quê:** tiram das entidades de domínio responsabilidades técnicas (persistência, despacho por tipo, autorização), mantendo-as simples.

### 3.7 Low Coupling e High Cohesion (Baixo Acoplamento e Alta Coesão)
- O front conhece só rotas e o DTO da operação, não as regras de saldo, matrícula ou cupom.
- Cada comando trata de um único tipo de operação (alta coesão).
- `Movement` é apenas um lançamento; o histórico é preservado porque nada é editado.
- O estorno não depende da tela que originou a operação: ele usa só os dados guardados na `BusinessOperation`.

---

## 4. Integração com a arquitetura existente

**Arquitetura:** React (Vite) → API REST Spring Boot (`ApiController`) → JPA/Hibernate (`Repositories`) → MySQL (Docker). E-mails via `MailService` (MailHog local / Brevo em produção).

| Camada | O que foi adicionado/alterado |
|---|---|
| **Domínio (`Domain.java`)** | Entidade `BusinessOperation` (tabela `operacoes`); enums `OperationType` (`ENVIO`, `RESGATE`, `ESTORNO_ENVIO`, `ESTORNO_RESGATE`) e `OperationStatus` (`PENDENTE`, `EFETIVADA`, `CANCELADA`); `MovementType` ganhou `ESTORNO_ENVIO` e `ESTORNO_RESGATE`; `Movement` ganhou a referência `operacao`. |
| **Persistência (`Repositories.java`)** | `BusinessOperationRepository` com `findLockedById` (lock pessimista contra execução/estorno simultâneos), `findAllByOrderByCriadaEmDesc` e `findBySolicitanteIdOrderByCriadaEmDesc`. |
| **API (`ApiController.java`)** | Novas rotas `POST /api/operacoes`, `POST /api/operacoes/{id}/executar`, `POST /api/operacoes/{id}/cancelar`, `POST /api/admin/operacoes/{id}/estornar`, `GET /api/operacoes`. As rotas antigas (`/professores/enviar` e `/resgates/{id}`) foram mantidas e agora também criam uma operação e a executam na hora. |
| **Regras de saldo** | O cálculo de saldo e de "moedas recebidas" (usado pelas políticas de benefício da Release 2) considera os lançamentos de estorno. |
| **Segurança (`AuthService`)** | Executar/cancelar: só o próprio solicitante. Estornar: só o administrador. Listar: usuário vê as próprias operações; administrador vê todas. |
| **Front-end (`App.jsx`)** | Aba **Operações** (professor, aluno e admin) com botões Executar, Cancelar e Estornar; opção **Deixar pendente** no envio e no resgate. |
| **Transações** | Tudo roda em `@Transactional`: se uma validação ou o envio de e-mail falhar, nada é gravado e a operação continua `PENDENTE`. |

---

## 5. Diagrama de Estados – `BusinessOperation`

![Diagrama de estados da BusinessOperation](diagrama_estados_operacao.png)

**Resumo das transições**

| De | Evento [condição] / ação | Para |
|---|---|---|
| (início) | criarOperação [usuário autenticado com o papel certo] / salvar | PENDENTE |
| PENDENTE | executar [validação falhou] / rollback + erro | PENDENTE |
| PENDENTE | cancelar [solicitante = usuário logado] / canceladaEm = agora | CANCELADA |
| PENDENTE | executar [matrícula, saldo, vantagem ativa, política elegível] / lançar Movements, gerar cupom, e-mails | EFETIVADA (Sem estorno) |
| EFETIVADA – Sem estorno | estornar [condição não atendida] / erro | EFETIVADA – Sem estorno |
| EFETIVADA – Sem estorno | estornar [estorno = null; ENVIO: aluno tem saldo; RESGATE: cupom GERADO] / criar ESTORNO_* + lançamentos opostos | EFETIVADA – Estornada |
| EFETIVADA – Estornada | estornar / erro (já possui estorno) | EFETIVADA – Estornada |

"Estornada" é um subestado de EFETIVADA: o `status` gravado continua `EFETIVADA` e o que muda é o campo `estorno`, que passa a apontar para a operação compensatória. Assim o histórico financeiro original é preservado.

---

## 6. Diagrama de Visão Geral – fluxo da funcionalidade

![Diagrama de visão geral](diagrama_visao_geral_operacoes.png)

**Fluxo principal:** solicitante pede envio/resgate → sistema registra a operação → (se não ficar pendente) executa o comando → valida → efetiva (lançamentos, cupom, e-mails).

**Fluxos alternativos:**
- **Pendente:** o solicitante consulta a aba Operações e escolhe **Executar** ou **Cancelar**.
- **Validação falhou:** a transação é desfeita, a mensagem é exibida e a operação continua pendente para nova tentativa.
- **Estorno negado:** operação já estornada, cupom já utilizado pela empresa ou aluno sem saldo para devolver.
- **Estorno aceito:** é gerada a operação compensatória ligada à original; envio devolve moedas ao professor e resgate devolve moedas ao aluno e cancela o cupom.
