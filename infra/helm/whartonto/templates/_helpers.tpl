{{/*
Expand the name of the chart.
*/}}
{{- define "whartonto.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/*
Create chart name and version as used by the chart label.
*/}}
{{- define "whartonto.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/*
Common labels
*/}}
{{- define "whartonto.labels" -}}
helm.sh/chart: {{ include "whartonto.chart" . }}
{{ include "whartonto.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{/*
Selector labels (specific to a component)
*/}}
{{- define "whartonto.selectorLabels" -}}
app.kubernetes.io/name: {{ include "whartonto.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}

{{/*
Create the name of the service account to use
*/}}
{{- define "whartonto.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
{{ default (include "whartonto.name" .) .Values.serviceAccount.name }}
{{- else -}}
{{ default "default" .Values.serviceAccount.name }}
{{- end -}}
{{- end -}}

{{/*
Full name of a component: <release>-<component>
*/}}
{{- define "whartonto.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- $name := default (include "whartonto.name" .) .Values.nameOverride -}}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/* Canonical service names used by consumers. */}}
{{- define "whartonto.apiService" -}}
{{- default (printf "%s-api" (include "whartonto.fullname" .)) .Values.api.serviceName -}}
{{- end -}}

{{/*
Component-specific name: <chart-name>-<component>
*/}}
{{- define "whartonto.componentName" -}}
{{- $full := include "whartonto.fullname" . -}}
{{- printf "%s-%s" $full .component | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/*
Component labels with the component name added
*/}}
{{- define "whartonto.componentLabels" -}}
{{ include "whartonto.labels" . }}
app.kubernetes.io/component: {{ .component }}
{{- end -}}

{{/*
Component selector labels
*/}}
{{- define "whartonto.componentSelectorLabels" -}}
{{ include "whartonto.selectorLabels" . }}
app.kubernetes.io/component: {{ .component }}
{{- end -}}

{{/*
Resolve a full image reference from an explicit dict:
  { registry, repository, tag }
registry is optional; when empty, repository must already be fully qualified
or resolve against the cluster's default registry.
*/}}
{{- define "whartonto.image" -}}
{{- $registry := .registry | default "" -}}
{{- $repo := .repository -}}
{{- $tag := .tag | default "latest" -}}
{{- $ref := $repo -}}
{{- if $registry -}}
{{- $ref = printf "%s/%s" $registry $repo -}}
{{- end -}}
{{- printf "%s:%s" $ref $tag -}}
{{- end -}}

{{/*
Resolve an application image (api / web) using the shared image.registry.
Expects .repository/.tag; registry comes from .Values.image.registry.
*/}}
{{- define "whartonto.appImage" -}}
{{- include "whartonto.image" (dict "registry" .Values.image.registry "repository" .repository "tag" .tag) -}}
{{- end -}}
