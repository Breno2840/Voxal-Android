# Voxal-Android

Cliente Android nativo do [Voxal](https://github.com/ErwannRobin/Voxal), desenvolvido em Kotlin e Jetpack Compose.

## Objetivo

Criar uma implementação Android verdadeiramente nativa, sem navegador, WebView ou camada Capacitor, mantendo interoperabilidade com as salas e os participantes do Voxal original.

## Base técnica

- Kotlin + Jetpack Compose + Material 3
- Android nativo (sem Flutter, Java de aplicação ou layouts XML)
- WebRTC nativo para áudio P2P
- Cliente de sinalização compatível com PeerJS
- Protocolo de sala compatível com o Voxal original
- Identificador: `com.breno2840.voxal`

## Compatibilidade

O protocolo de aplicação atualmente documentado pelo Voxal original é a versão 5. A implementação deve acompanhar o repositório upstream e manter mudanças de protocolo aditivas e tolerantes.

Topologia prevista:
- Sinalização em estrela: anfitrião ↔ participantes via PeerJS DataConnection.
- Áudio em malha completa: participante ↔ participante via WebRTC.
- Áudio nunca deve ser encaminhado por SFU.
- Migração de anfitrião segue a cadeia autoritativa de sucessores publicada pelo anfitrião.

Referência técnica: [Arquitetura e protocolo do Voxal](https://github.com/ErwannRobin/Voxal/blob/main/docs/architecture.md) e [migração de anfitrião](https://github.com/ErwannRobin/Voxal/blob/main/docs/host-migration.md).

## Estado atual

A estrutura inicial do aplicativo nativo e a compilação automatizada estão configuradas. A comunicação interoperável ainda será implementada e testada em etapas; esta base inicial não deve ser considerada uma versão funcional de chamadas.

## Desenvolvimento

Abra o projeto no Android Studio. O workflow do GitHub Actions executa `assembleDebug` a cada atualização da branch `main`.

Licença do projeto: a definir antes da primeira distribuição. Consulte a licença e as atribuições das bibliotecas utilizadas.
