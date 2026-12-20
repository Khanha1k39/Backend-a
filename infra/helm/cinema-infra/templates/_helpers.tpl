{{- define "cinema-infra.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "cinema-infra.commonLabels" -}}
helm.sh/chart: {{ include "cinema-infra.chart" . }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: cinema-booking-infra
{{- end -}}
