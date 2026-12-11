---
name: economical-testing
description: Executa e valida builds, testes unitários e de integração com escopo proporcional ao risco, logs compactos e reaproveitamento de evidências; use em Java, Angular, Flutter, Node.js e outros projetos.
---

# Testes econômicos

Aplique esta skill ao planejar, executar ou revisar verificações. Preserve as instruções e gates obrigatórios do projeto.


- Use comandos e ferramentas já existentes no projeto; não crie outro agente para executar testes. LOW: compilação e testes diretamente afetados; MEDIUM: testes afetados e do módulo quando necessário; HIGH: módulos e integração afetados; CRITICAL: suíte completa pertinente e integração exigida. Nunca dispense gates obrigatórios do projeto, CI ou critérios de aceite.
- Evite clean/install e suíte completa por hábito; use wrapper, seleção de módulo/classe e execução incremental quando compatíveis com o projeto. Amplie o escopo se dependências, contratos, configuração de build ou regressões justificarem.
- Capture stdout/stderr em arquivo temporário fora do repositório. Retorne apenas comando, diretório, código de saída, duração, contagens obtidas de relatório real (ou NÃO DISPONÍVEL), caminho do log e trecho limitado de falhas. Não despeje logs completos, nem exponha segredos. Consulte trechos adicionais somente para diagnosticar.
- Vincule cada evidência à versão real do workspace (incluindo mudanças não commitadas e arquivos novos relevantes), comando, ambiente e escopo. SHA do HEAD isolado não basta. Registre PASS/FAIL/NOT_RUN; zero testes não comprova aprovação de um gate de testes.
- Reviewer mantém revisão independente do diff e dos testes, mas reutiliza evidência válida do Implementer; não repete build/teste por padrão. Execute novamente somente se versão/ambiente/escopo mudou, evidência é insuficiente, há suspeita concreta de regressão ou gate exige execução independente. Após correção, invalide apenas evidências afetadas; não declare PASS sem execução ou evidência verificável.
- Não tente corrigir indefinidamente falhas preexistentes ou de infraestrutura; registre causa observada, preserve logs e respeite orçamento do fluxo. Se disponível, use scripts/Invoke-CompactTest.ps1 relativo à pasta desta skill (ou equivalente local) para capturar saída; não instale dependências ou copie scripts para projeto sem necessidade/autorização.

## Execução

1. Identifique a tecnologia, comandos existentes, critérios de aceite e escopo afetado.
2. Leia somente a referência necessária: [Java](references/java.md), [Angular](references/angular.md), [Flutter](references/flutter.md), [Node.js](references/nodejs.md).
3. Execute o runner PowerShell 7 em `scripts/Invoke-CompactTest.ps1`, resolvendo seu caminho a partir da pasta desta skill, com diretório de trabalho do projeto e argumentos separados. Exemplo em uma sessão PowerShell:

```powershell
& $runner -Command mvn.cmd -Arguments @('-B','-ntp','test','-Dtest=MinhaClasseTest') -WorkingDirectory $project -FailureTail 0
```

Defina $runner e $project com os caminhos reais antes de executar. Se PowerShell 7 não estiver disponível, use a ferramenta local existente, redirecione saída para arquivo temporário e preserve o código de saída. Não instale ferramentas sem autorização.

4. Leia somente trechos necessários e higienizados de logs em falha; não passe segredos em argumentos. O runner informa sucesso do comando, não aprovação automática do gate de testes. Verifique contagens reais quando disponíveis e confirme execução dos testes esperados.
5. Registre comando, diretório, ambiente, versão do workspace (incluindo arquivos novos e alterações relevantes), escopo, resultado, duração, contagens reais ou NÃO DISPONÍVEL e caminho da evidência. Identifique evidências próprias e reutilizadas. Não repita execução válida por padrão.
6. Limpe os logs temporários quando não forem mais necessários, sem apagar evidências exigidas.
