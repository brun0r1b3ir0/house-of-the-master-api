-- Habilidades e Falhas no estado da ficha: toda ficha passa a ter as duas listas.
-- Só cria a lista que falta: lista já gravada nunca é trocada. Idempotente. Não altera atualizada_em nem
-- grava eventos no log (correção de dados, sem autor).
update ficha
set estado = estado
    || case when jsonb_typeof(estado -> 'habilidades') is distinct from 'array'
            then '{"habilidades": []}'::jsonb else '{}'::jsonb end
    || case when jsonb_typeof(estado -> 'falhas') is distinct from 'array'
            then '{"falhas": []}'::jsonb else '{}'::jsonb end
where jsonb_typeof(estado -> 'habilidades') is distinct from 'array'
   or jsonb_typeof(estado -> 'falhas') is distinct from 'array';
