{{- define "eap.name" -}}
eap-platform
{{- end -}}

{{- define "eap.labels" -}}
app.kubernetes.io/part-of: eap
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version }}
{{- end -}}

{{- define "eap.envName" -}}
{{ . | replace "-" "_" | upper }}
{{- end -}}
