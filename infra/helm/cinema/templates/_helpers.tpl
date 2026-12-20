{{- define "cinema.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "cinema.commonLabels" -}}
helm.sh/chart: {{ include "cinema.chart" . }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: cinema-booking
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end -}}

{{- define "cinema.secretName" -}}
{{- if .Values.secrets.existingSecret -}}
{{ .Values.secrets.existingSecret }}
{{- else -}}
{{ .Release.Name }}-secrets
{{- end -}}
{{- end -}}

{{- define "cinema.configMapName" -}}
{{ .Release.Name }}-common-config
{{- end -}}

{{- define "cinema.image" -}}
{{- $root := .root -}}
{{- $name := .name -}}
{{- $svc := .svc -}}
{{- $tag := default $root.Values.global.imageTag $svc.image.tag -}}
{{- if $svc.image.repository -}}
{{ $svc.image.repository }}:{{ $tag }}
{{- else if $root.Values.global.imageRegistry -}}
{{ $root.Values.global.imageRegistry }}/{{ $root.Values.global.imagePrefix }}{{ $name }}:{{ $tag }}
{{- else -}}
{{ $root.Values.global.imagePrefix }}{{ $name }}:{{ $tag }}
{{- end -}}
{{- end -}}
