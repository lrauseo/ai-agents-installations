# Java

Prefira o wrapper existente (mvnw/mvnw.cmd ou gradlew/gradlew.bat). Maven: `-B -ntp test -Dtest=MinhaClasseTest`; multimódulo: `-pl modulo -am test` quando compatível. Seleção com -am pode exigir configuração de Surefire para módulos sem a classe; não suprima falhas sem verificar que os testes alvo rodaram. Gradle: `:modulo:test --tests pacote.MinhaClasseTest`. Use relatórios Surefire/Failsafe ou Gradle para contagens reais. Execute integração/verify e build completo quando exigidos. Evite clean/install sem necessidade.
