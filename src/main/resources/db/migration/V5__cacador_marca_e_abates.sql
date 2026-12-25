-- Campos do Caçador no estado da ficha: marca (nivel, runas, regeneracao) e abates de bruxos e lobisomens.
-- Só completa o que falta: valor já gravado nunca é trocado. Idempotente. Não altera atualizada_em nem
-- grava eventos no log (correção de dados, sem autor).
update ficha
set estado = estado
    || jsonb_build_object(
        'abates',
        '{"vampiros": 0, "bruxos": 0, "lobisomens": 0, "outros": 0}'::jsonb
            || case when jsonb_typeof(estado -> 'abates') = 'object' then estado -> 'abates' else '{}'::jsonb end,
        'marca',
        '{"nivel": 0, "runas": [], "regeneracao": 0}'::jsonb
            || case when jsonb_typeof(estado -> 'marca') = 'object' then estado -> 'marca' else '{}'::jsonb end)
where not (jsonb_typeof(estado -> 'marca') is not distinct from 'object'
           and jsonb_exists_all(estado -> 'marca', array['nivel', 'runas', 'regeneracao'])
           and jsonb_typeof(estado -> 'abates') is not distinct from 'object'
           and jsonb_exists_all(estado -> 'abates', array['vampiros', 'bruxos', 'lobisomens', 'outros']));
