# Sentiment API в Kubernetes

Java 21 и Spring Boot. Сервис определяет тональность текста по простому словарю. Классификатор соответствует базовому mock-варианту задания.

Профиль Minikube и контекст Kubernetes называются `sentiment-docker`. Ресурсы приложения находятся в пространстве имён `sentiment`. Если кластер запущен и образ `sentiment:1.0` готов, начни с пункта 2.

## 1. Собрать и проверить контейнер

Запускай команды из папки проекта при работающем Docker Desktop.

~~~zsh
docker build -t sentiment:1.0 . &&
docker image ls sentiment:1.0
~~~

У сборки `linux/arm64` в Docker Desktop столбец `SIZE` показывает **144 МБ (143 992 688 байт)**. Контейнер вернул HTTP 200 для всех трёх примеров и отдал метрики Prometheus.

После сборки запусти контейнер.

~~~zsh
docker run --rm -p 127.0.0.1:18082:8080 sentiment:1.0
~~~

В другой вкладке проверь три ответа API и выгрузку метрик. Ожидаемые метки по порядку: `positive`, `negative` и `neutral`.

~~~zsh
curl -fsS -w '\nHTTP %{http_code}\n' 'http://127.0.0.1:18082/api/sentiment?text=hello'
curl -fsS -w '\nHTTP %{http_code}\n' 'http://127.0.0.1:18082/api/sentiment?text=bad'
curl -fsS -w '\nHTTP %{http_code}\n' 'http://127.0.0.1:18082/api/sentiment?text=table'
curl -fsS 'http://127.0.0.1:18082/actuator/prometheus' | sed -n '1,10p'
~~~

Останови тестовый контейнер через `Ctrl+C`.

## 2. Поднять Minikube и применить манифесты

Если профиль ещё не запущен, запусти его через Docker Desktop.

~~~zsh
minikube start -p sentiment-docker --driver=docker --cpus=2 --memory=3072
~~~

Для запущенного профиля проверь статус `Ready`, затем включи Metrics Server и загрузи образ.

~~~zsh
kubectl --context sentiment-docker get nodes
minikube -p sentiment-docker addons enable metrics-server
minikube -p sentiment-docker image load sentiment:1.0
~~~

Из папки проекта создай пространство имён, установи Traefik и примени манифесты приложения.

~~~zsh
kubectl --context sentiment-docker create namespace sentiment --dry-run=client -o yaml \
  | kubectl --context sentiment-docker apply -f -
helm repo add traefik https://traefik.github.io/charts
helm repo update traefik
helm upgrade --install traefik traefik/traefik --version 43.1.0 \
  --kube-context sentiment-docker -n sentiment -f k8s/traefik-values.yaml --wait --timeout 5m

kubectl --context sentiment-docker -n sentiment apply -f k8s/app.yaml
kubectl --context sentiment-docker -n sentiment rollout status deployment/sentiment --timeout=180s
kubectl --context sentiment-docker -n sentiment get deploy,svc,ingress,hpa,pods
~~~

В отдельной вкладке открой доступ к Traefik и оставь команду запущенной.

~~~zsh
kubectl --context sentiment-docker -n sentiment port-forward svc/traefik 18081:80
~~~

Проверь запрос через Ingress.

~~~zsh
curl -fsS -H 'Host: sentiment.local' -w '\nHTTP %{http_code}\n' \
  'http://127.0.0.1:18081/api/sentiment?text=hello'
~~~

В отдельной вкладке открой туннель к сервису `sentiment`. Minikube назначит свободный локальный порт и выведет URL. [Доступ к сервисам](https://minikube.sigs.k8s.io/docs/handbook/accessing/)

~~~zsh
minikube -p sentiment-docker service sentiment -n sentiment --url
~~~

Оставь туннель открытым. В основной вкладке вставь URL после команды `read` и нажми Enter.

~~~zsh
read -r sentiment_service_url
curl -fsS -w '\nHTTP %{http_code}\n' \
  "${sentiment_service_url%/}/api/sentiment?text=hello"
~~~

## 3. Проверить HPA под нагрузкой

Проверь, что HPA получает CPU-метрики, а у Deployment готовы три реплики.

~~~zsh
kubectl --context sentiment-docker -n sentiment top pods -l app=sentiment
kubectl --context sentiment-docker -n sentiment get hpa sentiment -w
~~~

Оставь наблюдение запущенным. В отдельной вкладке запусти нагрузку. `hey` можно установить через `brew install hey`.

~~~zsh
hey -z 3m -c 40 -host sentiment.local 'http://127.0.0.1:18081/api/sentiment?text=hello'
~~~

Сохрани число реплик и CPU до нагрузки, в пике и после снятия нагрузки. Порог HPA составляет 50% от запроса в 50m CPU, минимум три реплики, максимум шесть. Если CPU не доходит до порога, повтори тест с `-c 80`. При уменьшении числа реплик учтено окно стабилизации в 60 секунд.

## 4. Запустить мониторинг

~~~zsh
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo update prometheus-community
helm upgrade --install monitoring prometheus-community/kube-prometheus-stack \
  --kube-context sentiment-docker -n sentiment -f k8s/monitoring-values.yaml --wait --timeout 10m

kubectl --context sentiment-docker wait --for=condition=Established \
  crd/servicemonitors.monitoring.coreos.com --timeout=120s
kubectl --context sentiment-docker -n sentiment apply \
  -f k8s/servicemonitor.yaml -f k8s/grafana-dashboard.yaml
~~~

В отдельной вкладке открой Prometheus.

~~~zsh
kubectl --context sentiment-docker -n sentiment port-forward svc/observe-prometheus 9090:9090
~~~

В другой вкладке открой Grafana.

~~~zsh
kubectl --context sentiment-docker -n sentiment port-forward svc/grafana 3000:80
~~~

В [Prometheus Targets](http://127.0.0.1:9090/targets) проверь, что у `sentiment` три цели со статусом `UP` при трёх репликах. В [Grafana](http://127.0.0.1:3000) войди как `admin` и открой дашборд **Sentiment API**. Его загружает ConfigMap с меткой `grafana_dashboard`. Grafana покажет частоту запросов, когда Prometheus успеет собрать несколько замеров после первых обращений к API.

Пароль Grafana можно получить командой.

~~~zsh
kubectl --context sentiment-docker -n sentiment get secret grafana \
  -o jsonpath='{.data.admin-password}' | base64 -D
printf '\n'
~~~

