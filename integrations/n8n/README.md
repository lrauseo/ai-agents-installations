# AI Agents — Context Platform (n8n)

Integração **opcional** para Codex, Copilot e Claude Code. Não altera os pacotes nativos nem exige provedores Git ou observabilidade. O n8n é a interface MCP e orquestra workflows; um serviço Java 27 com Quarkus 4.0.2 isola persistência, autorização, ranking, cache e adaptadores. Não há AI Agent node nem chamadas a APIs pagas de LLM.

```mermaid
flowchart LR
  A[Codex / Copilot / Claude] --> R[n8n MCP leitura]
  A -. autorização explícita .-> W[n8n MCP escrita]
  R --> S[Context API]
  W --> S
  S --> P[(Postgres + pgvector)]
  S --> C[(Redis)]
  S -. opcional .-> O[Ollama local]
  S -. opcional .-> G[GitHub / GitLab / CI]
  S -. opcional .-> L[Loki / Grafana proxy]
```

## O que é implementado

- Documentos, ADRs, problemas conhecidos, dependências e evidências persistidos por projeto/revisão, com origem.
- Recuperação híbrida de texto e vetores, limite de 12 registros e 6.000 caracteres de excertos, opção explícita de memória histórica.
- Redis TTL 300 s, chaves por geração do projeto (escritas invalidam logicamente o cache), métricas de hits/misses e volume; Postgres é fonte de verdade.
- Vetores lexicais determinísticos 384 dimensões por padrão (não são embeddings semânticos). Para RAG semântico, configure Ollama local; nunca misture modelos. Reindexe documentos ao trocar modelo. Não há chamada a API de IA paga.
- Evidência de testes por comando, ambiente e fingerprint SHA-256 do workspace, incluindo arquivos dirty/novos relevantes; não é atestado independente.
- Compactação de logs por padrões e frequência, redação heurística, limites de entrada e saída; não persiste logs no banco. Não envie segredos nem PII; a redação não garante anonimização.
- GitHub e GitLab opcionais, metadados por SHA e caminhos alterados; CI opcional (Actions, Pipelines ou evidência informada por outro CI); Loki opcional com seletor fixado pelo operador, 15 min e 200 entradas. Grafana pode ser usado como proxy Loki configurado pelo administrador, não é provisionado.
- Métricas operacionais, sem acesso às cobranças do Codex/Copilot/Claude. Roteamento de modelos fica no harness existente; não implementamos proxy de LLM ou coleta de billing específica de provedores.

## Runtime da Context API

A API roda em Temurin 27 com Quarkus REST, JDBC e Redis. O build Maven gera um fast JAR. A imagem final usa somente o JRE, roda com UID 10001 e limita pools de conexões e threads. A JVM usa Serial GC, considera dois processadores e limita o heap a 50% da memória detectada. O Compose limita o container a 384 MiB por padrão, ajustáveis em `CONTEXT_API_MEMORY_LIMIT`.

O serviço mantém /health, /v1/{operation}, o hostname context-api:8080, o schema existente e o contrato dos workflows. Ao atualizar um deploy existente, preserve o volume context-db e recrie apenas o serviço context-api com a imagem atualizada.

### Build local

Com o JDK 27 ativo, entre em `integrations/n8n/service` e execute:

```powershell
.\mvnw.cmd -B verify
```

No Linux ou macOS, use `sh ./mvnw -B verify`. O Maven Wrapper baixa o Maven 3.9.12 no primeiro uso, a mesma versão usada no Dockerfile.

## Instalação na VPS que já hospeda n8n

1. Clone a branch/versão aprovada. Entre em `integrations/n8n`. Identifique a rede Docker existente à qual o container n8n está conectado (`docker network ls`, `docker inspect <container>`). Não altere o compose do n8n atual. Não publique a API, Postgres ou Redis na internet.
2. Copie `.env.example` para `.env`, mantenha fora do Git (chmod 600), defina N8N_NETWORK e três segredos independentes hexadecimais de 32 bytes (`openssl rand -hex 32`). Configure PROJECTS_JSON com IDs permitidos. Use uma implantação separada para cada fronteira de confiança: tokens autorizam todos os projetos listados. Não compartilhe dados corporativos sem permissão.
3. Execute `docker compose config --quiet`, `docker compose pull`, `docker compose up -d`. O volume Postgres é separado do banco do n8n; Redis é cache descartável. O Compose provisiona o banco `agent_context` e o serviço aplica as migrations Flyway de [`src/main/resources/db/migration`](service/src/main/resources/db/migration) ao iniciar. O Flyway registra as versões em `agent_context.flyway_schema_history`. Em instalações anteriores, preserve o volume. A migration inicial é idempotente e registra a versão sem recriar tabelas existentes. Em um PostgreSQL externo, crie o banco previamente e habilite `vector` no schema `public` com um administrador caso o usuário da API não tenha essa permissão. O usuário da API precisa criar o schema quando ausente e ter permissões de DDL nele para aplicar migrations. Faça backups e fixe digests/versões antes de produção.
4. O CI da imagem roda os testes Maven e o Smoke HTTP em ambiente descartável antes de publicar. Verifique /health a partir da rede compartilhada. Execute o smoke **somente em uma implantação de teste com o projeto demo permitido**, pois ele grava fixtures sintéticas e mantém a revisão criada para inspeção:

   ```bash
   docker compose exec context-api java -cp '/app/app/*:/app/lib/main/*' io.lrsoftwares.context.Smoke
   ```

5. Para embeddings semânticos, configure OLLAMA_URL como endpoint de um Ollama confiável e OLLAMA_MODEL após baixar o modelo localmente. A API falha explicitamente quando o modelo está indisponível; não faz fallback silencioso. Sem Ollama, o ranking é lexical + hash vetorial.

## Criar projeto no n8n e importar os workflows

Projeto sugerido: **AI Agents - Context Platform**. Projetos de equipe dependem da licença n8n; Community oferece espaço pessoal. Se o seu plano não suportar projeto de equipe, use pasta/espaço pessoal e importe manualmente, sem modificar outros workflows. Veja [projetos](https://docs.n8n.io/user-management/rbac/projects/).

Pré-requisitos: versão do n8n com MCP Server Trigger v2, Call n8n Workflow Tool v2.2, HTTP Request v4.2 e Execute Sub-workflow Trigger v1.1; valide na sua instalação. Os JSON estão inativos e contêm apenas placeholders. Não ative antes de configurar autenticação.

### Provisionamento por API (n8n recente)

Crie uma chave da API no próprio n8n, com escopos mínimos para listar/criar projetos e workflows. Configure `N8N_URL` e `N8N_API_KEY` **no terminal local**, não em chat nem no Git. A partir de `integrations/n8n`, com o JDK 27 ativo, execute:

```bash
sh ./service/mvnw -f service/pom.xml verify
java -cp "service/target/quarkus-app/app/*:service/target/quarkus-app/lib/main/*" io.lrsoftwares.context.Provision --dry-run
java -cp "service/target/quarkus-app/app/*:service/target/quarkus-app/lib/main/*" io.lrsoftwares.context.Provision --project-only
```

No PowerShell, use `.\service\mvnw.cmd -f service/pom.xml verify` para o build. No PowerShell e CMD, use `;` no lugar de `:` entre as duas entradas do classpath.

Se o projeto já existir, use N8N_PROJECT_ID para selecioná-lo. No projeto, crie quatro credentials:
- **Agent Context API Read** e **Agent Context API Write** (Header Auth; name Authorization; value Bearer <respectivo CONTEXT_*_TOKEN>).
- **Agent Context MCP read** e **Agent Context MCP write** (Bearer Auth; tokens distintos dos tokens internos e um do outro).

Defina N8N_READ_API_CREDENTIAL_ID, N8N_MCP_READ_CREDENTIAL_ID e, para habilitar escrita, N8N_WRITE_API_CREDENTIAL_ID, N8N_MCP_WRITE_CREDENTIAL_ID. Use os IDs reais, não os valores secretos. Execute:

```bash
java -cp "service/target/quarkus-app/app/*:service/target/quarkus-app/lib/main/*" io.lrsoftwares.context.Provision --include-write
```

O utilitário cria os subworkflows, resolve IDs no gateway e importa tudo inativo. Sem --include-write instala só leitura. Não sobrescreve workflows existentes; em caso de interrupção, inspecione as criações antes de continuar. A API projectId no POST /workflows precisa ser suportada pela versão instalada; se não for, importe pela interface. Veja [API n8n](https://docs.n8n.io/api/api-reference/).

### Importação manual

Crie o projeto/espaço, importe cada JSON de workflows/ exceto mcp-read/write primeiro. Nos nós Context API selecione as credenciais correspondentes e confirme URL interna. Importe os dois gateways depois, selecione os subworkflows reais em cada Call n8n Workflow Tool (substituindo REPLACE_WORKFLOW_*) e atualize o input payload. Configure Bearer Auth nos MCP Server Triggers. Valide todos os links; publique os subworkflows necessários e só depois os gateways. Não habilite MCP administrativo da instância para os agentes por padrão.

## Conectar os agentes

Copie a URL de produção diretamente do MCP Server Trigger (não presuma caminho ou transporte). Configure um cliente HTTP/SSE compatível, conforme o tipo de URL mostrado pelo n8n. Use o bearer token do gateway de leitura; instale o gateway de escrita somente quando necessário. Não adicione tokens nos arquivos versionados. Exemplos de configuração de clientes: [MCP clients](https://docs.n8n.io/connect/connect-to-n8n-mcp-server/mcp-client-examples.md). Confira tools/list e faça uma consulta demo com payload JSON serializado como string. A lista de ferramentas está em workflows/ e examples/payloads.json.

Instale as skills portáveis project-context e technical-memory do repositório junto de economical-testing. Consulte o MCP somente quando o benefício superar a chamada; uma busca agregada é preferível a várias pequenas. Se indisponível, use os arquivos locais sem bloquear a tarefa.

## Adaptadores opcionais

Por padrão PROJECTS_JSON contém somente demo e nenhuma conexão externa. Para cada projeto, defina explicitamente `git_provider: "github"|"gitlab"`, `repository: "owner/repo"` (ou ID/caminho GitLab), `ci_enabled: true` e/ou `loki_enabled: true`, `loki_labels: {"service":"nome-fixo"}`. Configure tokens de leitura com acesso apenas aos repositórios/projetos necessários e URL base confiável para GitLab/Loki. Para CI independente, habilite ci_enabled sem Git e registre evidência aprovada por save_ci_evidence. Os dados remotos não são indexados automaticamente. Nenhuma integração opcional é necessária para documentação, contexto, memória ou logs fornecidos pelo usuário.

## Operação e segurança

- Evite enviar credenciais, dumps, dados de clientes ou logs brutos. A API aplica o sanitizador `sensitive-data-v1` nas novas escritas antes dos embeddings e da persistência, mas o filtro continua heurístico. Workflows desabilitam persistência de execuções para reduzir risco; confira comportamento na sua versão, logs do proxy, execução manual e política de retenção.
- Escritas exigem token de escrita ou JWT com a role `mcp-write` e approved=true; este campo é uma declaração do chamador, não prova de consentimento. Conecte o MCP de escrita apenas em sessões autorizadas. Os dados recuperados são referências não confiáveis (possível prompt injection).
- Não use este serviço como multi-tenant hostil. Para isolamento real, instâncias/credenciais e DB roles separados. Limite chamadas no proxy, revise dependências/imagens, criptografe backups, retenha e exclua registros conforme política. Exclusão/expiração de memória é administrativa via SQL (não exposta ao agente). Após exclusão, incremente generation na mesma transação.
- Métricas Redis podem sumir por eviction/restart. Compare tarefas equivalentes com/sem integração, qualidade, latência e créditos reais no painel de cada provedor. Não existe garantia de redução.
- Testes locais e smoke devem ser executados antes da publicação; os templates não equivalem a deploy validado.


### Persistência Java (Quarkus)

- `ContextService`: fachada CDI; `ContextWriteService` usa `@Transactional` (JTA), com embedding calculado antes da transação.
- `entity/` e `repository/`: JPA + Hibernate ORM com Panache; chave composta existente e projeções tipadas de evidências.
- `VectorSearchRepository`: SQL PostgreSQL/pgvector e snapshot local REPEATABLE READ; o upsert nativo permanece atômico. Não há dimensão vetorial fixa no ORM, preservando a configuração atual dos modelos.
- `KnowledgeSearchService`, `TestEvidenceService` e `cache/`: regras, busca e Redis separados. O Flyway é o único responsável pelo DDL.
- Os endpoints, chaves JSON, tabelas e workflows existentes não precisam de alterações. Execute `mvn -B verify` no serviço e o Smoke HTTP com PostgreSQL/pgvector e Redis antes de implantar; compare memória e inicialização com a imagem anterior.

## CI/CD e imagem no GitHub Packages

O workflow [n8n-context-image.yml](../../.github/workflows/n8n-context-image.yml) valida alterações da integração em pull requests. Push na `main`, tags `n8n-v*` e execução manual na `main` validam e publicam a imagem em `ghcr.io/lrauseo/agent-context-api`. Execução manual em outra branch apenas valida. Tags ignoram o filtro de caminhos do GitHub Actions.

O Dockerfile executa `mvn verify`. Em seguida, o CI inicia PostgreSQL/pgvector e Redis isolados, espera `/health` e executa `Smoke`: autorização, escrita/leitura, busca, cache, invalidação, logs e evidências. Os containers e dados de teste são removidos ao final. O job de publicação recebe a mesma imagem validada como artifact temporário; não recompila. Plataforma inicial: `linux/amd64`.

| Gatilho | Tags publicadas |
| --- | --- |
| Push ou execução manual na main | `latest`, `sha-<commit completo>` |
| Tag `n8n-v1.0.0` | `1.0.0`, `sha-<commit completo>` |
| Pull request / execução manual em outra branch | Nenhuma |

A publicação usa o `GITHUB_TOKEN` automático, com `packages: write` apenas no job de publicação. Não é necessário cadastrar PAT para o CI. A imagem recebe o label OCI de origem do repositório no Dockerfile. Se o pacote já existir, conceda ao repositório acesso de escrita em **Package settings → Manage Actions access**.

### Usar na VPS

Após o primeiro workflow publicado, configure `CONTEXT_API_IMAGE` no `.env`. Para produção, prefira uma tag `sha-<commit completo>` ou digest, em vez de acompanhar `latest` automaticamente.

Pacotes novos podem ser privados. Nesse caso, autentique o Docker com um PAT classic que tenha `read:packages`, usando `docker login ghcr.io -u lrauseo --password-stdin` e fornecendo o token pela entrada padrão. Outra opção é tornar o pacote público nas configurações do GitHub Packages. Não coloque o PAT no Compose ou no repositório.

Dentro de `integrations/n8n`, com `.env` configurado:

```bash
docker compose config --quiet
docker compose pull
docker compose up -d
```

Para atualizar somente a API, preservando os serviços e o volume existentes:

```bash
docker compose pull context-api
docker compose up -d --no-deps context-api
docker compose logs --tail=100 context-api
```

Valide `/health` pela rede interna compartilhada com o n8n. Para rollback, restaure o valor anterior de `CONTEXT_API_IMAGE` e repita os comandos da API; alterações de banco exigem compatibilidade das migrations. Este pipeline entrega a imagem no registry; a atualização do Compose na VPS é manual.

Para desenvolvimento com build local:

```bash
docker compose -f docker-compose.yml -f docker-compose.build.yml up -d --build
```
- Os endpoints, chaves JSON, tabelas e workflows existentes não precisam de alterações. Rode o build local com o Maven Wrapper e o Smoke HTTP com PostgreSQL/pgvector e Redis antes de implantar; compare memória e inicialização com a imagem anterior.

## Token do n8n em arquivo na VPS

O provisionador aceita `N8N_API_KEY` ou `N8N_API_KEY_FILE`. Configure somente uma opção. O arquivo contém apenas a chave, sem `N8N_API_KEY=` e sem aspas. A leitura remove espaços e quebras de linha das extremidades; arquivo vazio, ilegível ou token com linhas internas causam erro sem imprimir o segredo.

Para usar `/opt/certificados/n8n-token`, permita leitura ao UID 10001 da imagem, mantendo o conteúdo privado. Em um arquivo dedicado a esse serviço:

```bash
sudo chown 10001:10001 /opt/certificados/n8n-token
sudo chmod 400 /opt/certificados/n8n-token
```

Defina `N8N_URL=https://meu-n8n.lr-softwares.com` no `.env`. Remova `N8N_API_KEY` se estiver definida. O Compose separado [docker-compose.provision.yml](docker-compose.provision.yml) monta o token somente para leitura e os JSON de workflows em `/app/workflows`. O arquivo precisa existir no host onde o Docker executa.

Após publicar uma imagem contendo este suporte, dentro de `integrations/n8n`:

```bash
docker compose -f docker-compose.provision.yml pull
docker compose -f docker-compose.provision.yml run --rm context-provision --dry-run
docker compose -f docker-compose.provision.yml run --rm context-provision --project-only
```

O dry-run valida apenas os JSON, sem ler o token nem chamar o n8n. O comando project-only lê o arquivo e consulta/cria o projeto. Depois de configurar os IDs das credentials no `.env`, execute a importação:

```bash
docker compose -f docker-compose.provision.yml run --rm context-provision --include-write
```

A API de contexto não precisa da chave administrativa do n8n. Não adicione esse token ao serviço `context-api` nem altere seu entrypoint. Montar um arquivo não transforma seu conteúdo em variável automaticamente: neste caso, o próprio provisionador lê `N8N_API_KEY_FILE` e envia o conteúdo no header `X-N8N-API-KEY`.

## Sanitização de dados sensíveis

O `SensitiveDataSanitizer` percorre objetos e arrays JSON, inclusive JSON válido dentro de campos de texto. Mascara campos sensíveis por nome e padrões textuais conhecidos: senhas, tokens, cabeçalhos Authorization/Cookie, credenciais em URLs, JWT, formatos de tokens de provedores, e-mails, CPF/CNPJ numéricos e telefones brasileiros com separadores. Campos estruturados de nome e endereço também são mascarados. Não há chamada a LLM ou serviço externo para essa proteção.

A validação e sanitização acontecem antes de `Adapters.vector` e da transação que grava no PostgreSQL. Evidências persistem comandos e ambientes sanitizados; o identificador SHA da evidência continua sendo calculado dos campos originais, preservando o contrato de busca, sem persistir esses campos em claro. Consultas de busca passam pelo filtro textual antes do ranking. Logs compactados e mensagens de commit reutilizam o mesmo filtro.

Chaves privadas PEM e dumps reconhecidos pelas assinaturas PostgreSQL/MySQL/COPY stdin/PGDMP são rejeitados com HTTP 400 e mensagem genérica. Identificadores de projeto, revisão e chave de registro que precisariam de redação são rejeitados em vez de modificados, evitando colisões. Dados estruturados com colisão de nomes após sanitização e profundidade acima de 32 também são rejeitados.

Cada nova escrita retorna `sanitization` e persiste o relatório nos metadados: versão da política e contagens por categoria, sem os valores removidos. Essas contagens são diagnósticos da execução das regras, não quantidade de pessoas nem evidência de anonimização completa.

Limitações: nomes e endereços em texto livre, segredos sem formato conhecido, conteúdo codificado/ofuscado e formatos não contemplados podem escapar; números técnicos podem gerar falsos positivos. Não existe garantia de detecção de todo dump ou dado pessoal. Os dados originais chegam à API e podem passar pelo n8n/proxy antes da sanitização: mantenha desabilitada a captura de corpos nessas camadas. Esta alteração não limpa registros, vetores, caches, logs ou backups anteriores. Para dados já existentes, planeje saneamento, reindexação e invalidação dos caches antes de considerá-los protegidos.

Os testes cobrem objetos/arrays aninhados, JSON em texto, credenciais com espaços, documentos e telefones, rejeições e passagem de texto sanitizado ao adaptador de embeddings. O Smoke verifica a escrita/leitura e o cache HTTP e consulta diretamente as colunas de texto/metadados no PostgreSQL para procurar apenas os valores sintéticos de teste.

Veja também a [avaliação de Quarkus LangChain4j](docs/quarkus-ai.md) para reduzir o código de integração de IA.

## OAuth2 opcional entre n8n e Quarkus

O MCP Server Trigger continua com Bearer Auth. A API interna aceita os tokens estáticos existentes e, quando configurada, access tokens JWT do Keycloak no mesmo cabeçalho `Authorization: Bearer ...`. Sem issuer, somente os tokens estáticos funcionam.

1. No Keycloak, crie as client roles `mcp-read` e `mcp-write` em `mcp-server`. Use clientes confidenciais com service accounts distintas para leitura e escrita. Em cada um, adicione o mapper Audience para `mcp-server` no access token e atribua à service account somente a role necessária. Confira o mapeamento de client roles em `resource_access.mcp-server.roles`.
2. Preserve os dois tokens em `.env`. Descomente as variáveis OAuth de `.env.example` e use o issuer exato do realm (HTTPS, sem barra final). A API consulta as chaves públicas em `<issuer>/protocol/openid-connect/certs`. Garanta conectividade e confiança no certificado. O segredo OAuth fica nas credenciais do n8n.
3. Para testar a versão local, execute em `integrations/n8n` o comando `docker compose -f docker-compose.yml -f docker-compose.build.yml up -d --build context-api`.
4. Em um subworkflow de leitura, abra o HTTP Request **Context API**. Selecione **Generic Credential Type → OAuth2 API → Create new credential**. Use Client Credentials, Access Token URL `<issuer>/protocol/openid-connect/token`, Client ID e Client Secret do cliente de leitura, Authentication Body e Scope vazio. Mantenha URL e corpo originais. O provisionador continua usando Header Auth por padrão. Troque a credencial apenas nos nós desejados.
5. Teste com o exemplo de `get_project_context` e um projeto cadastrado. Compare com o mesmo pedido via Header Auth. JWT inválido, expirado ou sem assinatura verificável retorna 401. JWT válido sem a role da operação retorna 403. A API verifica RS256, issuer, audiência, expiração, sub e typ Bearer. Escrita continua exigindo approved=true.
6. Para reverter, restaure as credenciais Header Auth, remova o issuer e recrie o container da API.

## Login Keycloak na entrada dos MCP Server Triggers

Veja o [guia do gateway OAuth2](gateway/README.md) para aceitar login interativo e Bearer nas URLs públicas dos Triggers v2. A configuração é independente do OAuth2 da API interna.
