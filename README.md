# meeTrena

Medição com a câmera (ARCore), feita para uso de obra. Sem internet, sem anúncios, sem analytics e sem conta.

**Base:** adaptação do [StreetMeasure](https://github.com/streetcomplete/StreetMeasure) (Apache License 2.0).
Licença em [LICENSE.txt](LICENSE.txt) e atribuições em [NOTICE](NOTICE).

## Estado

Etapa 1 (em revisão): medição linear com a câmera, nível, histórico local, foto na galeria,
estado do rastreamento e medida real da trena para conferir o erro.

Etapa 2 (depois da aprovação): retângulo, cômodo, altura de parede, exportação em PDF e CSV.

## Requisitos

- Android 10 ou superior (minSdk 29).
- Aparelho com suporte ao ARCore (o app exige câmera AR para instalar, como no original).
- Galaxy S24 Plus é o aparelho de teste.

## Compilar (debug)

Requer JDK 21 (o projeto usa `compileOptions` 21) e Android SDK com platform 36 e build-tools 35/36.

```powershell
$env:JAVA_HOME = 'C:\Users\Miguel Campos\AppData\Local\Programs\Java\jdk-21'
.\gradlew.bat assembleDebug
```

O APK sai em `app\build\outputs\apk\debug\app-debug.apk`.

Testes unitários (distância, erro, unidades):

```powershell
.\gradlew.bat testDebugUnitTest
```

## Créditos

- StreetMeasure e StreetComplete (Apache 2.0): base do app.
- Google ARCore e Sceneform: licenças próprias do Google, ver os termos do ARCore.
