# BatMeter — Monitor Contínuo de Saúde de Bateria

Aplicativo Android independente em Kotlin + Jetpack Compose projetado para estimar a capacidade real (`mAh`) e a saúde (`%`) da bateria **sem exigir o ritual de descarregar de 100% a 0% e recarregar de 0% a 100%**.

Otimizado para o **Samsung Galaxy A13 4G (`SM-A135M` / `SM-A135F`, `5.000 mAh` Típica / `4.900 mAh` Nominal — `EB-BA135ABY`)** rodando One UI stock **sem necessidade de root**, funcionando também em qualquer aparelho Android 10+.

---

## Como funciona o algoritmo contínuo

1. **Ancoragem em bordas exatas (`ActiveSessionTracker`):**
   - Ao conectar o carregador em qualquer porcentagem (ex.: `34%`), o app aguarda a primeira virada inteira (`35%`) para eliminar o viés fracionário inicial (`34,0%..34,9%`) e integra a corrente real entrando na célula pelo método trapezoidal:
     $$\Delta Q = \int I(t)\,dt \quad (\text{em mAh})$$
   - Se uma carga passar por `92%–94%` rumo aos `100%`, um *checkpoint* automático é salvo antes da região final de gotejamento/balanceamento CV (`95%–100%`), evitando distorções térmicas e não-linearidades no topo.
2. **Convergência estatística ao longo dos dias (`BatteryMathEngine`):**
   - Cada sessão parcial $\ge 8\%$ recebe um peso proporcional ao quadrado da amplitude ($\Delta\%^2$), estabilidade térmica, densidade de amostragem e decaimento temporal.
   - Sessões atípicas (ex.: cabo desconectado ou reinício) são atenuadas automaticamente pelo filtro robusto **MAD / Tukey** sem corromper o histórico aprendido.
   - Conforme você carrega o aparelho normalmente no dia a dia, a barra de erro (`±mAh`) diminui e o índice de **Confiança (`0%–99%`)** sobe progressivamente.
3. **Resistência Interna ($R_i$ em $\text{m}\Omega$):**
   - Mede automaticamente $\frac{\Delta V}{\Delta I}$ nas transições rápidas de corrente ($\ge 350\text{ mA}$), fornecendo um indicador complementar do desgaste químico da bateria.
4. **Economia de bateria:**
   - Durante a descarga (fora da tomada), não segura *wake lock* e apenas escuta passivamente os eventos `ACTION_BATTERY_CHANGED` do sistema.
   - Apenas enquanto está na tomada (`isCharging == true`), amostra `BatteryManager` a cada `2,5 s` para integrar a curva de carga completa com precisão.

---

## Compilação

```bash
./gradlew test assembleRelease
```

Para instalar o APK diretamente no **Galaxy A13 4G** conectado via ADB:
```bash
adb install -r BatMeter-v1.0.0.apk
```
*(Na primeira abertura em celulares Samsung One UI, toque em **"Liberar App"** no banner inicial para permitir execução irrestrita em segundo plano.)*
